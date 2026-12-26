package io.github.madebymaybe.homestaydiary.sync

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** Mapping between epoch-days and CalendarContract millisecond timestamps. */
object CalendarDates {
    const val MILLIS_PER_DAY: Long = 86_400_000L

    /** All-day events use UTC midnight, so the epoch-day maps directly to UTC millis. */
    fun epochDayToUtcMillis(epochDay: Long): Long = epochDay * MILLIS_PER_DAY

    fun utcMillisToEpochDay(utcMillis: Long): Long = Math.floorDiv(utcMillis, MILLIS_PER_DAY)

    /**
     * All-day event: [start, end) in UTC millis. End is exclusive and always at least one day after start.
     */
    fun allDayRangeToEpochDays(startMillis: Long, endMillis: Long): Pair<Long, Long> {
        val start = utcMillisToEpochDay(startMillis)
        var end = utcMillisToEpochDay(endMillis)
        if (end <= start) end = start + 1
        return start to end
    }

    /**
     * Timed event: converts instants to local dates in [zone]. If the event ends exactly at midnight,
     * the next day is the check-out day; otherwise the check-out day is the day after the end date.
     * Always returns at least one night.
     */
    fun timedMillisToEpochRange(startMillis: Long, endMillis: Long, zone: ZoneId): Pair<Long, Long> {
        val start = Instant.ofEpochMilli(startMillis).atZone(zone)
        val end = Instant.ofEpochMilli(endMillis).atZone(zone)
        val startDay = start.toLocalDate().toEpochDay()
        var endDay = if (end.toLocalTime() == LocalTime.MIDNIGHT) {
            end.toLocalDate().toEpochDay()
        } else {
            end.toLocalDate().toEpochDay() + 1
        }
        if (endDay <= startDay) endDay = startDay + 1
        return startDay to endDay
    }
}
