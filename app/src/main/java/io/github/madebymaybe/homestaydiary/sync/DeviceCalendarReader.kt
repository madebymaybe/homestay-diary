package io.github.madebymaybe.homestaydiary.sync

import android.content.ContentResolver
import android.content.ContentUris
import android.provider.CalendarContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class DeviceCalendarEvent(
    /** Stable key for this occurrence (event id + occurrence day), used as ExternalBlock.uid. */
    val eventKey: String,
    val eventId: Long,
    val title: String,
    val startEpochDay: Long,
    val endEpochDay: Long
)

data class DeviceCalendarEvents(
    val calendarId: Long,
    val calendarName: String,
    val events: List<DeviceCalendarEvent>
)

/** Pure mapping of one CalendarContract.Instances row to a block interval (unit-testable). */
object DeviceInstanceMapper {
    fun map(
        eventId: Long,
        title: String?,
        beginMillis: Long,
        endMillis: Long,
        allDay: Boolean,
        zone: ZoneId
    ): DeviceCalendarEvent {
        val (startDay, endDay) = if (allDay) {
            CalendarDates.allDayRangeToEpochDays(beginMillis, endMillis)
        } else {
            CalendarDates.timedMillisToEpochRange(beginMillis, endMillis, zone)
        }
        return DeviceCalendarEvent(
            eventKey = "$eventId:$startDay",
            eventId = eventId,
            title = title?.trim().orEmpty(),
            startEpochDay = startDay,
            endEpochDay = endDay
        )
    }

    /** Converts a single non-recurring Events row (used when an instance has no END value). */
    fun endForMissingEnd(startMillis: Long, allDay: Boolean, zone: ZoneId): Long {
        return if (allDay) {
            startMillis + CalendarDates.MILLIS_PER_DAY
        } else {
            val startDay = Instant.ofEpochMilli(startMillis).atZone(zone).toLocalDate()
            startDay.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        }
    }
}

/**
 * Reads expanded instances (including recurring events and exceptions) of a device calendar for the
 * booking horizon [today - 1 day, today + 270 days]. Recurring blocks therefore do not vanish.
 */
interface DeviceCalendarReader {
    suspend fun readCalendarEvents(calendarId: Long): DeviceCalendarEvents?
}

class AndroidDeviceCalendarReader(private val resolver: ContentResolver) : DeviceCalendarReader {
    override suspend fun readCalendarEvents(calendarId: Long): DeviceCalendarEvents? = withContext(Dispatchers.IO) {
        try {
            val calendarName = readCalendarName(calendarId) ?: return@withContext null
            val today = LocalDate.now()
            val beginMillis = CalendarDates.epochDayToUtcMillis(today.minusDays(1).toEpochDay())
            val endMillis = CalendarDates.epochDayToUtcMillis(today.plusDays((HORIZON_DAYS + 1).toLong()).toEpochDay())
            val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also { builder ->
                ContentUris.appendId(builder, beginMillis)
                ContentUris.appendId(builder, endMillis)
            }.build()
            val projection = arrayOf(
                CalendarContract.Instances.CALENDAR_ID,
                CalendarContract.Instances.EVENT_ID,
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.ALL_DAY
            )
            val cursor = resolver.query(uri, projection, null, null, null) ?: return@withContext null
            val zone = ZoneId.systemDefault()
            val events = LinkedHashMap<String, DeviceCalendarEvent>()
            cursor.use { c ->
                val calIdx = c.getColumnIndexOrThrow(CalendarContract.Instances.CALENDAR_ID)
                val eventIdx = c.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_ID)
                val titleIdx = c.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
                val beginIdx = c.getColumnIndexOrThrow(CalendarContract.Instances.BEGIN)
                val endIdx = c.getColumnIndexOrThrow(CalendarContract.Instances.END)
                val allDayIdx = c.getColumnIndexOrThrow(CalendarContract.Instances.ALL_DAY)
                while (c.moveToNext() && events.size < MAX_EVENTS_PER_CALENDAR) {
                    if (c.getLong(calIdx) != calendarId) continue
                    if (c.isNull(beginIdx)) continue
                    val begin = c.getLong(beginIdx)
                    val allDay = c.getInt(allDayIdx) != 0
                    val end = if (c.isNull(endIdx) || c.getLong(endIdx) <= begin) {
                        DeviceInstanceMapper.endForMissingEnd(begin, allDay, zone)
                    } else {
                        c.getLong(endIdx)
                    }
                    val event = DeviceInstanceMapper.map(
                        eventId = c.getLong(eventIdx),
                        title = if (c.isNull(titleIdx)) "" else c.getString(titleIdx),
                        beginMillis = begin,
                        endMillis = end,
                        allDay = allDay,
                        zone = zone
                    )
                    events[event.eventKey] = event
                }
            }
            DeviceCalendarEvents(calendarId, calendarName, events.values.toList())
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun readCalendarName(calendarId: Long): String? {
        return resolver.query(
            ContentUris.withAppendedId(CalendarContract.Calendars.CONTENT_URI, calendarId),
            arrayOf(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
        }
    }

    companion object {
        const val HORIZON_DAYS = 270
        private const val MAX_EVENTS_PER_CALENDAR = 5000
    }
}
