package io.github.madebymaybe.homestaydiary.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class IcalRruleTest {

    private fun day(year: Int, month: Int, date: Int): Long = LocalDate.of(year, month, date).toEpochDay()

    private fun vevent(vararg lines: String): String =
        (listOf("BEGIN:VEVENT") + lines.toList() + listOf("END:VEVENT")).joinToString("\r\n")

    private fun calendar(vararg events: String, method: String? = null): String = buildString {
        append("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Test//EN\r\n")
        if (method != null) append("METHOD:").append(method).append("\r\n")
        events.forEach { append(it); append("\r\n") }
        append("END:VCALENDAR\r\n")
    }

    private fun starts(ics: String, windowStart: Long? = null, windowEnd: Long? = null, maxInstances: Int = IcalParser.DEFAULT_MAX_INSTANCES): List<Long> =
        IcalParser.parseResult(ics, windowStart, windowEnd, maxInstances).events.map { it.startEpochDay }

    // ------------------------------------------------------------ validation

    @Test
    fun htmlLoginPageIsNotAValidCalendar() {
        val result = IcalParser.parseResult("<html><body>Please log in</body></html>")
        assertFalse(result.validCalendar)
        assertTrue(result.events.isEmpty())
        assertTrue(result.invalidReason!!.contains("did not return a valid calendar"))
    }

    @Test
    fun truncatedCalendarWithoutEndTagIsInvalid() {
        val truncated = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\n" +
            vevent("UID:x", "DTSTART;VALUE=DATE:20261228", "DTEND;VALUE=DATE:20261230")
        val result = IcalParser.parseResult(truncated)
        assertFalse(result.validCalendar)
        assertTrue(result.invalidReason!!.contains("incomplete"))
        assertTrue(result.events.isEmpty())
    }

    @Test
    fun calendarWithoutBeginTagIsInvalidEvenIfItHasAnEvent() {
        val body = vevent("UID:x", "DTSTART;VALUE=DATE:20261228") + "\r\nEND:VCALENDAR"
        assertFalse(IcalParser.parseResult(body).validCalendar)
    }

    @Test
    fun headerOnlyCalendarIsValidWithZeroEvents() {
        val result = IcalParser.parseResult("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nEND:VCALENDAR\r\n")
        assertTrue(result.validCalendar)
        assertTrue(result.events.isEmpty())
        assertTrue(result.warnings.isEmpty())
    }

    @Test
    fun methodCancelIsValidCalendarWithZeroEvents() {
        val ics = calendar(
            vevent("UID:x", "DTSTART;VALUE=DATE:20261228"),
            method = "CANCEL"
        )
        val result = IcalParser.parseResult(ics)
        assertTrue(result.validCalendar)
        assertTrue(result.events.isEmpty())
    }

    @Test
    fun beginAndEndTagsAreCaseInsensitiveAndTolerateSurroundingWhitespace() {
        // Note: a leading space on a later line would be a folded continuation line per RFC 5545,
        // so only leading whitespace on the first line and trailing whitespace are tested here.
        val ics = "  begin:vcalendar\r\n" +
            vevent("UID:x", "DTSTART;VALUE=DATE:20261228", "DTEND;VALUE=DATE:20261230") + "\r\n" +
            "END:vcalendar   \r\n"
        val result = IcalParser.parseResult(ics)
        assertTrue(result.validCalendar)
        assertEquals(1, result.events.size)
    }

    // ------------------------------------------------------------ RRULE expansion

    @Test
    fun dailyWithIntervalAndCount() {
        val ics = calendar(
            vevent(
                "UID:daily-1",
                "SUMMARY:Every third day",
                "DTSTART;VALUE=DATE:20261207",
                "DTEND;VALUE=DATE:20261208",
                "RRULE:FREQ=DAILY;INTERVAL=3;COUNT=3"
            )
        )
        val result = IcalParser.parseResult(ics)
        assertTrue(result.validCalendar)
        assertEquals(
            listOf(day(2026, 12, 7), day(2026, 12, 10), day(2026, 12, 13)),
            result.events.map { it.startEpochDay }
        )
        assertEquals(
            listOf("daily-1#${day(2026, 12, 7)}", "daily-1#${day(2026, 12, 10)}", "daily-1#${day(2026, 12, 13)}"),
            result.events.map { it.uid }
        )
        assertTrue(result.warnings.isEmpty())
    }

    @Test
    fun weeklyWithCount() {
        val ics = calendar(
            vevent(
                "UID:weekly-count",
                "SUMMARY:Weekly",
                "DTSTART;VALUE=DATE:20261207",
                "DTEND;VALUE=DATE:20261208",
                "RRULE:FREQ=WEEKLY;COUNT=4"
            )
        )
        val expected = listOf(
            LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 14),
            LocalDate.of(2026, 12, 21), LocalDate.of(2026, 12, 28)
        ).map { it.toEpochDay() }
        assertEquals(expected, starts(ics))
    }

    @Test
    fun weeklyWithUntilIsInclusive() {
        val ics = calendar(
            vevent(
                "UID:weekly-until",
                "DTSTART;VALUE=DATE:20261207",
                "DTEND;VALUE=DATE:20261208",
                "RRULE:FREQ=WEEKLY;UNTIL=20261221"
            )
        )
        assertEquals(
            listOf(day(2026, 12, 7), day(2026, 12, 14), day(2026, 12, 21)),
            starts(ics)
        )
    }

    @Test
    fun weeklyWithByDayAcrossWeek() {
        val ics = calendar(
            vevent(
                "UID:weekly-byday",
                "DTSTART;VALUE=DATE:20261207",
                "DTEND;VALUE=DATE:20261208",
                "RRULE:FREQ=WEEKLY;BYDAY=MO,WE,FR;COUNT=4"
            )
        )
        // 7 Dec 2026 is a Monday.
        assertEquals(
            listOf(day(2026, 12, 7), day(2026, 12, 9), day(2026, 12, 11), day(2026, 12, 14)),
            starts(ics)
        )
    }

    @Test
    fun weeklyWithIntervalAndByDaySkipsWeeks() {
        val ics = calendar(
            vevent(
                "UID:weekly-interval",
                "DTSTART;VALUE=DATE:20261207",
                "DTEND;VALUE=DATE:20261208",
                "RRULE:FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,FR;COUNT=4"
            )
        )
        assertEquals(
            listOf(day(2026, 12, 7), day(2026, 12, 11), day(2026, 12, 21), day(2026, 12, 25)),
            starts(ics)
        )
    }

    @Test
    fun monthlyKeepsDayOfMonth() {
        val ics = calendar(
            vevent(
                "UID:monthly-1",
                "DTSTART;VALUE=DATE:20260115",
                "DTEND;VALUE=DATE:20260116",
                "RRULE:FREQ=MONTHLY;COUNT=3"
            )
        )
        assertEquals(
            listOf(day(2026, 1, 15), day(2026, 2, 15), day(2026, 3, 15)),
            starts(ics)
        )
    }

    @Test
    fun monthlyOnThe31stSkipsMonthsWithoutA31st() {
        val ics = calendar(
            vevent(
                "UID:monthly-31",
                "DTSTART;VALUE=DATE:20260131",
                "DTEND;VALUE=DATE:20260201",
                "RRULE:FREQ=MONTHLY;COUNT=3"
            )
        )
        assertEquals(
            listOf(day(2026, 1, 31), day(2026, 3, 31), day(2026, 5, 31)),
            starts(ics)
        )
    }

    @Test
    fun monthlyWithInterval() {
        val ics = calendar(
            vevent(
                "UID:monthly-interval",
                "DTSTART;VALUE=DATE:20260110",
                "DTEND;VALUE=DATE:20260111",
                "RRULE:FREQ=MONTHLY;INTERVAL=2;COUNT=3"
            )
        )
        assertEquals(
            listOf(day(2026, 1, 10), day(2026, 3, 10), day(2026, 5, 10)),
            starts(ics)
        )
    }

    @Test
    fun yearlyLeapDaySkipsNonLeapYears() {
        val ics = calendar(
            vevent(
                "UID:yearly-leap",
                "DTSTART;VALUE=DATE:20240229",
                "DTEND;VALUE=DATE:20240301",
                "RRULE:FREQ=YEARLY;COUNT=2"
            )
        )
        assertEquals(
            listOf(day(2024, 2, 29), day(2028, 2, 29)),
            starts(ics)
        )
    }

    @Test
    fun multiNightRecurrenceKeepsItsDuration() {
        val ics = calendar(
            vevent(
                "UID:multi",
                "DTSTART;VALUE=DATE:20261207",
                "DTEND;VALUE=DATE:20261209",
                "RRULE:FREQ=WEEKLY;COUNT=2"
            )
        )
        val events = IcalParser.parseResult(ics).events
        assertEquals(2, events.size)
        assertEquals(day(2026, 12, 7), events[0].startEpochDay)
        assertEquals(day(2026, 12, 9), events[0].endEpochDay)
        assertEquals(day(2026, 12, 14), events[1].startEpochDay)
        assertEquals(day(2026, 12, 16), events[1].endEpochDay)
        assertEquals("multi#${day(2026, 12, 14)}", events[1].uid)
    }

    @Test
    fun horizonBoundsUnboundedRecurrence() {
        val ics = calendar(
            vevent(
                "UID:open-daily",
                "DTSTART;VALUE=DATE:20261207",
                "DTEND;VALUE=DATE:20261208",
                "RRULE:FREQ=DAILY"
            )
        )
        val result = IcalParser.parseResult(
            ics,
            windowStartEpochDay = day(2026, 12, 10),
            windowEndEpochDay = day(2026, 12, 12)
        )
        assertEquals(
            listOf(day(2026, 12, 10), day(2026, 12, 11), day(2026, 12, 12)),
            result.events.map { it.startEpochDay }
        )
        assertEquals(3, result.events.size)
    }

    @Test
    fun countIsConsumedByOccurrencesBeforeTheWindow() {
        val ics = calendar(
            vevent(
                "UID:short-daily",
                "DTSTART;VALUE=DATE:20261207",
                "DTEND;VALUE=DATE:20261208",
                "RRULE:FREQ=DAILY;COUNT=3"
            )
        )
        // The whole series (7, 8, 9 Dec) ends before the window starts on 20 Dec.
        val result = IcalParser.parseResult(
            ics,
            windowStartEpochDay = day(2026, 12, 20),
            windowEndEpochDay = day(2026, 12, 31)
        )
        assertTrue(result.validCalendar)
        assertTrue(result.events.isEmpty())
    }

    @Test
    fun untilBeforeWindowEndsTheSeries() {
        val ics = calendar(
            vevent(
                "UID:until-daily",
                "DTSTART;VALUE=DATE:20261210",
                "DTEND;VALUE=DATE:20261211",
                "RRULE:FREQ=DAILY;UNTIL=20261212T235959Z"
            )
        )
        val result = IcalParser.parseResult(
            ics,
            windowStartEpochDay = day(2026, 12, 1),
            windowEndEpochDay = day(2026, 12, 31)
        )
        assertEquals(
            listOf(day(2026, 12, 10), day(2026, 12, 11), day(2026, 12, 12)),
            result.events.map { it.startEpochDay }
        )
    }

    @Test
    fun maxInstancesCapsExpansionAndAddsWarning() {
        val ics = calendar(
            vevent(
                "UID:cap",
                "DTSTART;VALUE=DATE:20261207",
                "DTEND;VALUE=DATE:20261208",
                "RRULE:FREQ=DAILY;COUNT=10"
            )
        )
        val result = IcalParser.parseResult(
            ics,
            windowStartEpochDay = day(2026, 12, 1),
            windowEndEpochDay = day(2026, 12, 31),
            maxInstances = 3
        )
        assertEquals(3, result.events.size)
        assertTrue(result.warnings.any { it.contains("first 3 events") })
    }

    @Test
    fun unsupportedFrequencyKeepsFirstOccurrenceAndWarns() {
        val ics = calendar(
            vevent(
                "UID:hourly-1",
                "SUMMARY:Odd",
                "DTSTART;VALUE=DATE:20261210",
                "DTEND;VALUE=DATE:20261211",
                "RRULE:FREQ=HOURLY;COUNT=5"
            )
        )
        val result = IcalParser.parseResult(ics)
        assertEquals(1, result.events.size)
        assertEquals("hourly-1", result.events[0].uid)
        assertEquals(day(2026, 12, 10), result.events[0].startEpochDay)
        assertTrue(result.warnings.any { it.contains("cannot expand") })
    }

    @Test
    fun recurrenceIdOverridesAreSkipped() {
        val ics = calendar(
            vevent(
                "UID:series-1",
                "DTSTART;VALUE=DATE:20261207",
                "DTEND;VALUE=DATE:20261208",
                "RRULE:FREQ=DAILY;COUNT=2"
            ),
            vevent(
                "UID:series-1",
                "RECURRENCE-ID;VALUE=DATE:20261208",
                "DTSTART;VALUE=DATE:20261209",
                "DTEND;VALUE=DATE:20261210"
            )
        )
        val result = IcalParser.parseResult(ics)
        assertEquals(
            listOf(day(2026, 12, 7), day(2026, 12, 8)),
            result.events.map { it.startEpochDay }
        )
    }

    @Test
    fun nonRecurringEventsAreNotChangedByWindowArguments() {
        val ics = calendar(
            vevent("UID:far-future", "DTSTART;VALUE=DATE:20271201", "DTEND;VALUE=DATE:20271203"),
            vevent("UID:past", "DTSTART;VALUE=DATE:20260101", "DTEND;VALUE=DATE:20260102")
        )
        val result = IcalParser.parseResult(
            ics,
            windowStartEpochDay = day(2026, 12, 26),
            windowEndEpochDay = day(2027, 9, 23)
        )
        assertEquals(listOf("far-future", "past"), result.events.map { it.uid })
    }

    @Test
    fun legacyParseStillReturnsExpandedEvents() {
        val ics = calendar(
            vevent(
                "UID:daily-legacy",
                "DTSTART;VALUE=DATE:20261207",
                "DTEND;VALUE=DATE:20261208",
                "RRULE:FREQ=DAILY;COUNT=2"
            )
        )
        assertEquals(2, IcalParser.parse(ics).size)
        assertTrue(IcalParser.parse("<html></html>").isEmpty())
    }
}
