package io.github.madebymaybe.homestaydiary.sync

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class CalendarDatesTest {

    private fun epochDay(year: Int, month: Int, day: Int): Long = LocalDate.of(year, month, day).toEpochDay()

    @Test
    fun epochDayZeroIsUnixEpochMidnight() {
        assertEquals(0L, CalendarDates.epochDayToUtcMillis(0))
        assertEquals(0L, CalendarDates.utcMillisToEpochDay(0))
    }

    @Test
    fun allDayCheckInMapsToUtcMidnightOfThatDate() {
        val epochDay = epochDay(2026, 12, 26)
        val millis = CalendarDates.epochDayToUtcMillis(epochDay)
        val expected = LocalDate.of(2026, 12, 26).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        assertEquals(expected, millis)
        assertEquals(epochDay, CalendarDates.utcMillisToEpochDay(millis))
    }

    @Test
    fun roundTripAcrossManyDays() {
        val days = listOf(epochDay(2026, 1, 1), epochDay(2026, 12, 26), epochDay(2027, 3, 1), epochDay(2024, 2, 29), -1L, 1L)
        days.forEach { day ->
            assertEquals(day, CalendarDates.utcMillisToEpochDay(CalendarDates.epochDayToUtcMillis(day)))
        }
    }

    @Test
    fun allDayRangeIsEndExclusive() {
        val start = CalendarDates.epochDayToUtcMillis(epochDay(2026, 12, 26))
        val end = CalendarDates.epochDayToUtcMillis(epochDay(2026, 12, 28))
        assertEquals(epochDay(2026, 12, 26) to epochDay(2026, 12, 28), CalendarDates.allDayRangeToEpochDays(start, end))
    }

    @Test
    fun allDayRangeWithMissingOrBadEndGivesOneNight() {
        val start = CalendarDates.epochDayToUtcMillis(epochDay(2026, 12, 26))
        assertEquals(epochDay(2026, 12, 26) to epochDay(2026, 12, 27), CalendarDates.allDayRangeToEpochDays(start, start))
        assertEquals(epochDay(2026, 12, 26) to epochDay(2026, 12, 27), CalendarDates.allDayRangeToEpochDays(start, start - CalendarDates.MILLIS_PER_DAY))
    }

    @Test
    fun timedEventEndIsRoundedUpToTheNextDayBoundary() {
        val zone = ZoneId.of("Asia/Kolkata")
        val start = LocalDateTime.of(2026, 12, 26, 14, 0).atZone(zone).toInstant().toEpochMilli()
        val end = LocalDateTime.of(2026, 12, 28, 11, 0).atZone(zone).toInstant().toEpochMilli()
        // 11:00 is not a day boundary, so the end is ceiled to 29 Dec 00:00 -> a 3-night block.
        assertEquals(epochDay(2026, 12, 26) to epochDay(2026, 12, 29), CalendarDates.timedMillisToEpochRange(start, end, zone))
    }

    @Test
    fun timedEventEndingAtMidnightChecksOutThatDay() {
        val zone = ZoneId.of("Asia/Kolkata")
        val start = LocalDateTime.of(2026, 12, 26, 14, 0).atZone(zone).toInstant().toEpochMilli()
        val end = LocalDateTime.of(2026, 12, 28, 0, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(epochDay(2026, 12, 26) to epochDay(2026, 12, 28), CalendarDates.timedMillisToEpochRange(start, end, zone))
    }

    @Test
    fun timedEventOnSameDayAlwaysCountsOneNight() {
        val zone = ZoneId.of("Asia/Kolkata")
        val start = LocalDateTime.of(2026, 12, 26, 14, 0).atZone(zone).toInstant().toEpochMilli()
        val end = LocalDateTime.of(2026, 12, 26, 16, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(epochDay(2026, 12, 26) to epochDay(2026, 12, 27), CalendarDates.timedMillisToEpochRange(start, end, zone))
    }

    @Test
    fun timedEventRunningPastMidnightCountsTwoNights() {
        val zone = ZoneId.of("Asia/Kolkata")
        val start = LocalDateTime.of(2026, 12, 26, 23, 0).atZone(zone).toInstant().toEpochMilli()
        val end = LocalDateTime.of(2026, 12, 27, 1, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(epochDay(2026, 12, 26) to epochDay(2026, 12, 28), CalendarDates.timedMillisToEpochRange(start, end, zone))
    }

    @Test
    fun timedEventAcrossNewYearInUtcZone() {
        val zone = ZoneOffset.UTC
        val start = LocalDateTime.of(2026, 12, 31, 15, 0).atZone(zone).toInstant().toEpochMilli()
        val end = LocalDateTime.of(2027, 1, 2, 10, 0).atZone(zone).toInstant().toEpochMilli()
        // Non-midnight end on 2 Jan is ceiled to 3 Jan.
        assertEquals(epochDay(2026, 12, 31) to epochDay(2027, 1, 3), CalendarDates.timedMillisToEpochRange(start, end, zone))
    }

    // ------------------------------------------- CalendarContract.Instances row mapping

    @Test
    fun deviceInstanceMapperMapsAllDayInstanceToEpochDays() {
        val start = CalendarDates.epochDayToUtcMillis(epochDay(2026, 12, 28))
        val end = CalendarDates.epochDayToUtcMillis(epochDay(2026, 12, 30))
        val event = DeviceInstanceMapper.map(
            eventId = 42,
            title = "  Family visit  ",
            beginMillis = start,
            endMillis = end,
            allDay = true,
            zone = ZoneOffset.UTC
        )
        assertEquals(epochDay(2026, 12, 28), event.startEpochDay)
        assertEquals(epochDay(2026, 12, 30), event.endEpochDay)
        assertEquals("42:${epochDay(2026, 12, 28)}", event.eventKey)
        assertEquals("Family visit", event.title)
        assertEquals(42L, event.eventId)
    }

    @Test
    fun recurringInstancesOfTheSameEventGetDistinctKeys() {
        val first = DeviceInstanceMapper.map(
            eventId = 7,
            title = "Every Monday",
            beginMillis = CalendarDates.epochDayToUtcMillis(epochDay(2026, 12, 7)),
            endMillis = CalendarDates.epochDayToUtcMillis(epochDay(2026, 12, 8)),
            allDay = true,
            zone = ZoneOffset.UTC
        )
        val second = DeviceInstanceMapper.map(
            eventId = 7,
            title = "Every Monday",
            beginMillis = CalendarDates.epochDayToUtcMillis(epochDay(2026, 12, 14)),
            endMillis = CalendarDates.epochDayToUtcMillis(epochDay(2026, 12, 15)),
            allDay = true,
            zone = ZoneOffset.UTC
        )
        assertEquals(7L, first.eventId)
        assertEquals(7L, second.eventId)
        org.junit.Assert.assertNotEquals(first.eventKey, second.eventKey)
        assertEquals("7:${epochDay(2026, 12, 7)}", first.eventKey)
        assertEquals("7:${epochDay(2026, 12, 14)}", second.eventKey)
    }

    @Test
    fun deviceInstanceMapperMapsTimedInstanceWithCeilToDay() {
        val zone = ZoneId.of("Asia/Kolkata")
        val start = LocalDateTime.of(2026, 12, 28, 18, 0).atZone(zone).toInstant().toEpochMilli()
        val end = LocalDateTime.of(2026, 12, 29, 9, 0).atZone(zone).toInstant().toEpochMilli()
        val event = DeviceInstanceMapper.map(
            eventId = 9,
            title = null,
            beginMillis = start,
            endMillis = end,
            allDay = false,
            zone = zone
        )
        assertEquals(epochDay(2026, 12, 28), event.startEpochDay)
        assertEquals(epochDay(2026, 12, 30), event.endEpochDay) // 9:00 on 29th rounds up to 30th
        assertEquals("", event.title)
        assertEquals("9:${epochDay(2026, 12, 28)}", event.eventKey)
    }

    @Test
    fun missingInstanceEndFallsBackToNextDay() {
        val zone = ZoneId.of("Asia/Kolkata")
        val start = LocalDateTime.of(2026, 12, 28, 12, 0).atZone(zone).toInstant().toEpochMilli()
        val allDayStart = CalendarDates.epochDayToUtcMillis(epochDay(2026, 12, 28))
        assertEquals(allDayStart + CalendarDates.MILLIS_PER_DAY, DeviceInstanceMapper.endForMissingEnd(allDayStart, true, zone))
        val mismatchedEnd = DeviceInstanceMapper.endForMissingEnd(start, false, zone)
        val startDay = LocalDateTime.of(2026, 12, 28, 12, 0).atZone(zone).toInstant().toEpochMilli()
        org.junit.Assert.assertTrue(mismatchedEnd > startDay)
        val event = DeviceInstanceMapper.map(9, "No end", start, mismatchedEnd, allDay = false, zone = zone)
        assertEquals(epochDay(2026, 12, 28), event.startEpochDay)
        assertEquals(epochDay(2026, 12, 29), event.endEpochDay)
    }
}
