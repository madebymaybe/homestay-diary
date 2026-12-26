package io.github.madebymaybe.homestaydiary.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class IcalParserTest {

    private fun day(year: Int, month: Int, date: Int): Long = LocalDate.of(year, month, date).toEpochDay()

    private fun calendar(vararg events: String): String = buildString {
        append("BEGIN:VCALENDAR\r\n")
        append("VERSION:2.0\r\n")
        append("PRODID:-//Test//EN\r\n")
        events.forEach { append(it); append("\r\n") }
        append("END:VCALENDAR\r\n")
    }

    @Test
    fun parsesAllDayEventWithExclusiveEnd() {
        val ics = calendar(
            "BEGIN:VEVENT",
            "UID:abc-123@airbnb.com",
            "SUMMARY:Reserved - Ramesh",
            "DTSTART;VALUE=DATE:20261226",
            "DTEND;VALUE=DATE:20261228",
            "END:VEVENT"
        )
        val events = IcalParser.parse(ics)
        assertEquals(1, events.size)
        assertEquals("abc-123@airbnb.com", events[0].uid)
        assertEquals("Reserved - Ramesh", events[0].summary)
        assertEquals(day(2026, 12, 26), events[0].startEpochDay)
        assertEquals(day(2026, 12, 28), events[0].endEpochDay)
    }

    @Test
    fun parsesTimedEventWithTzidUsingDatePart() {
        val ics = calendar(
            "BEGIN:VEVENT",
            "UID:timed-1@booking.com",
            "SUMMARY:Guest Booking",
            "DTSTART;TZID=Asia/Kolkata:20261226T140000",
            "DTEND;TZID=Asia/Kolkata:20261228T110000",
            "END:VEVENT"
        )
        val events = IcalParser.parse(ics)
        assertEquals(1, events.size)
        assertEquals(day(2026, 12, 26), events[0].startEpochDay)
        assertEquals(day(2026, 12, 28), events[0].endEpochDay)
    }

    @Test
    fun parsesUtcTimedEvent() {
        val ics = calendar(
            "BEGIN:VEVENT",
            "UID:utc-1",
            "DTSTART:20270101T183000Z",
            "DTEND:20270103T100000Z",
            "END:VEVENT"
        )
        val events = IcalParser.parse(ics)
        assertEquals(1, events.size)
        assertEquals(day(2027, 1, 1), events[0].startEpochDay)
        assertEquals(day(2027, 1, 3), events[0].endEpochDay)
    }

    @Test
    fun missingDtendMeansOneNight() {
        val ics = calendar(
            "BEGIN:VEVENT",
            "UID:no-end",
            "SUMMARY:One night only",
            "DTSTART;VALUE=DATE:20261226",
            "END:VEVENT"
        )
        val events = IcalParser.parse(ics)
        assertEquals(1, events.size)
        assertEquals(day(2026, 12, 26), events[0].startEpochDay)
        assertEquals(day(2026, 12, 27), events[0].endEpochDay)
    }

    @Test
    fun timedEventEndingOnSameDateBecomesOneNight() {
        val ics = calendar(
            "BEGIN:VEVENT",
            "UID:same-day",
            "DTSTART;TZID=Asia/Kolkata:20261226T140000",
            "DTEND;TZID=Asia/Kolkata:20261226T160000",
            "END:VEVENT"
        )
        val events = IcalParser.parse(ics)
        assertEquals(1, events.size)
        assertEquals(day(2026, 12, 26), events[0].startEpochDay)
        assertEquals(day(2026, 12, 27), events[0].endEpochDay)
    }

    @Test
    fun endBeforeStartIsTreatedAsOneNight() {
        val ics = calendar(
            "BEGIN:VEVENT",
            "UID:bad-end",
            "DTSTART;VALUE=DATE:20261228",
            "DTEND;VALUE=DATE:20261226",
            "END:VEVENT"
        )
        val events = IcalParser.parse(ics)
        assertEquals(1, events.size)
        assertEquals(day(2026, 12, 28), events[0].startEpochDay)
        assertEquals(day(2026, 12, 29), events[0].endEpochDay)
    }

    @Test
    fun methodCancelSkipsWholeFeed() {
        val ics = buildString {
            append("BEGIN:VCALENDAR\r\n")
            append("METHOD:CANCEL\r\n")
            append("BEGIN:VEVENT\r\n")
            append("UID:cancelled\r\n")
            append("DTSTART;VALUE=DATE:20261226\r\n")
            append("DTEND;VALUE=DATE:20261228\r\n")
            append("END:VEVENT\r\n")
            append("END:VCALENDAR\r\n")
        }
        assertTrue(IcalParser.parse(ics).isEmpty())
    }

    @Test
    fun methodCancelIsCaseInsensitiveAndToleratesLineFolding() {
        val ics = "BEGIN:VCALENDAR\nMETHOD:CAN\n CEL\nBEGIN:VEVENT\nUID:x\nDTSTART:20261226\nEND:VEVENT\nEND:VCALENDAR"
        assertTrue(IcalParser.parse(ics).isEmpty())
    }

    @Test
    fun eventWithoutDtstartIsSkipped() {
        val ics = calendar(
            "BEGIN:VEVENT",
            "UID:no-start",
            "SUMMARY:Broken",
            "DTEND;VALUE=DATE:20261228",
            "END:VEVENT",
            "BEGIN:VEVENT",
            "UID:good",
            "DTSTART;VALUE=DATE:20261226",
            "END:VEVENT"
        )
        val events = IcalParser.parse(ics)
        assertEquals(1, events.size)
        assertEquals("good", events[0].uid)
    }

    @Test
    fun statusCancelledEventIsSkipped() {
        val ics = calendar(
            "BEGIN:VEVENT",
            "UID:cancelled",
            "STATUS:CANCELLED",
            "DTSTART;VALUE=DATE:20261226",
            "END:VEVENT",
            "BEGIN:VEVENT",
            "UID:active",
            "DTSTART;VALUE=DATE:20261227",
            "END:VEVENT"
        )
        val events = IcalParser.parse(ics)
        assertEquals(listOf("active"), events.map { it.uid })
    }

    @Test
    fun unfoldedLinesWithSpacesAndTabsAreJoined() {
        val ics = "BEGIN:VCALENDAR\r\n" +
            "BEGIN:VEVENT\r\n" +
            "UID:folded-uid-\r\n" +
            " part1@example.com\r\n" +
            "SUMMARY:Family\r\n" +
            "\t stay\r\n" +
            "  space-continued\r\n" +
            "DTSTART;VALUE=DATE:20261226\r\n" +
            "DTEND;VALUE=DATE:20261227\r\n" +
            "END:VEVENT\r\n" +
            "END:VCALENDAR\r\n"
        val events = IcalParser.parse(ics)
        assertEquals(1, events.size)
        assertEquals("folded-uid-part1@example.com", events[0].uid)
        assertEquals("Family stay space-continued", events[0].summary)
    }

    @Test
    fun unfoldsCrLfLfAndCrLineEndings() {
        // CRLF, LF and lone CR are all line breaks; a following space/tab continues the previous line.
        assertEquals(listOf("A:hello", "B:2", "C:3"), IcalParser.unfold("A:hel\r\n lo\nB:2\rC:3"))
        assertEquals(listOf("A:hello", "B:2", "C:3"), IcalParser.unfold("A:hel\n lo\r\nB:2\rC:3"))
        assertEquals(listOf("A:hello", "B:2"), IcalParser.unfold("A:hel\r\n lo\nB:2"))
    }

    @Test
    fun escapedSummaryTextIsUnescaped() {
        val ics = calendar(
            "BEGIN:VEVENT",
            "UID:esc",
            "SUMMARY:Patel\\, Ramesh\\; family\\n2nd floor",
            "DTSTART;VALUE=DATE:20261226",
            "END:VEVENT"
        )
        val events = IcalParser.parse(ics)
        assertEquals("Patel, Ramesh; family 2nd floor", events[0].summary)
    }

    @Test
    fun eventWithoutUidGetsStableGeneratedUid() {
        val ics = calendar(
            "BEGIN:VEVENT",
            "SUMMARY:No uid",
            "DTSTART;VALUE=DATE:20261226",
            "END:VEVENT"
        )
        val first = IcalParser.parse(ics)
        val second = IcalParser.parse(ics)
        assertEquals(1, first.size)
        assertEquals("generated:No uid:2026-12-26:2026-12-27", first[0].uid)
        assertEquals(first[0].uid, second[0].uid)
    }

    @Test
    fun quotedParameterValuesAndExtraPropertiesAreTolerated() {
        val ics = calendar(
            "BEGIN:VEVENT",
            "UID:params-1",
            "DTSTART;TZID=\"Asia/Kolkata\";VALUE=DATE-TIME:20261226T140000",
            "DTEND;TZID=\"Asia/Kolkata\";VALUE=DATE-TIME:20261227T110000",
            "SUMMARY;LANGUAGE=en-IN:Deluxe Room",
            "X-CUSTOM-PROP:ignored",
            "END:VEVENT"
        )
        val events = IcalParser.parse(ics)
        assertEquals(1, events.size)
        assertEquals("Deluxe Room", events[0].summary)
        assertEquals(day(2026, 12, 26), events[0].startEpochDay)
        assertEquals(day(2026, 12, 27), events[0].endEpochDay)
    }

    @Test
    fun invalidDateIsSkippedWithoutCrashing() {
        val ics = calendar(
            "BEGIN:VEVENT",
            "UID:bad-date",
            "DTSTART;VALUE=DATE:20261399",
            "END:VEVENT"
        )
        assertTrue(IcalParser.parse(ics).isEmpty())
        assertFalse(IcalParser.parse("not a calendar at all").isNotEmpty())
    }

    @Test
    fun multipleEventsAreAllReturned() {
        val ics = calendar(
            "BEGIN:VEVENT\r\nUID:one\r\nDTSTART;VALUE=DATE:20261226\r\nDTEND;VALUE=DATE:20261228\r\nEND:VEVENT",
            "BEGIN:VEVENT\r\nUID:two\r\nDTSTART;VALUE=DATE:20261229\r\nDTEND;VALUE=DATE:20261230\r\nEND:VEVENT"
        )
        val events = IcalParser.parse(ics)
        assertEquals(listOf("one", "two"), events.map { it.uid })
    }
}
