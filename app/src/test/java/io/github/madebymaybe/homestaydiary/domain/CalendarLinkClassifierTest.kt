package io.github.madebymaybe.homestaydiary.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarLinkClassifierTest {

    @Test
    fun googleCalendarIcalAddressesIncludingWebcalAreDetected() {
        val secret = "https://calendar.google.com/calendar/ical/host%40gmail.com/private-abc123/basic.ics"
        val secretResult = CalendarLinkClassifier.classify(secret)
        assertEquals(CalendarLinkKind.GOOGLE_ICAL, secretResult.kind)
        assertEquals("calendar.google.com", secretResult.host)
        assertEquals(secret, secretResult.url)
        assertNull("Google addresses get no booking-site label", secretResult.suggestedLabel)

        val public = "https://calendar.google.com/calendar/ical/abc123/public/basic.ics"
        assertEquals(CalendarLinkKind.GOOGLE_ICAL, CalendarLinkClassifier.classify(public).kind)

        val webcal = "webcal://calendar.google.com/calendar/ical/host%40gmail.com/private-abc123/basic.ics"
        val webcalResult = CalendarLinkClassifier.classify(webcal)
        assertEquals(CalendarLinkKind.GOOGLE_ICAL, webcalResult.kind)
        assertEquals(webcal, webcalResult.url)
    }

    @Test
    fun bookingSiteIcsLinksAreDetectedWithSuggestedLabels() {
        val airbnb = CalendarLinkClassifier.classify("https://www.airbnb.co.in/calendar/ical/123456.ics?s=abc")
        assertEquals(CalendarLinkKind.BOOKING_ICAL, airbnb.kind)
        assertEquals("Airbnb", airbnb.suggestedLabel)
        assertEquals("www.airbnb.co.in", airbnb.host)

        assertEquals("Booking.com", CalendarLinkClassifier.classify("https://ical.booking.com/v1/calendars/1.ics").suggestedLabel)
        assertEquals("Agoda", CalendarLinkClassifier.classify("https://ycs.agoda.com/ical/123.ics").suggestedLabel)
        assertEquals("Vrbo", CalendarLinkClassifier.classify("https://www.vrbo.com/icalendar/abc.ics").suggestedLabel)
        assertEquals("go-mmt", CalendarLinkClassifier.classify("https://in.makemytrip.com/ical/rooms.ics").suggestedLabel)
        assertEquals("go-mmt", CalendarLinkClassifier.classify("https://www.goibibo.com/ical/rooms.ics").suggestedLabel)
        assertEquals("go-mmt", CalendarLinkClassifier.classify("https://extranet.go-mmt.com/v1/export.ics").suggestedLabel)

        val icalExtension = CalendarLinkClassifier.classify("https://example.com/feeds/rooms.ICAL")
        assertEquals(CalendarLinkKind.BOOKING_ICAL, icalExtension.kind)
        assertEquals("Booking link", icalExtension.suggestedLabel)

        val pathContainsIcs = CalendarLinkClassifier.classify("https://example.com/calendar/room.ics/extra")
        assertEquals(CalendarLinkKind.BOOKING_ICAL, pathContainsIcs.kind)

        val webcalBooking = CalendarLinkClassifier.classify("webcal://example.com/room.ics")
        assertEquals(CalendarLinkKind.BOOKING_ICAL, webcalBooking.kind)
        assertEquals("Booking link", webcalBooking.suggestedLabel)
    }

    @Test
    fun bookingComExtranetIcalHtmlLinksAreRecognised() {
        val bookingCom = CalendarLinkClassifier.classify(
            "https://admin.booking.com/hotel/hoteladmin/ical.html?t=abc123"
        )
        assertEquals(CalendarLinkKind.BOOKING_ICAL, bookingCom.kind)
        assertEquals("admin.booking.com", bookingCom.host)
        assertEquals("Booking.com", bookingCom.suggestedLabel)
        assertEquals("https://admin.booking.com/hotel/hoteladmin/ical.html?t=abc123", bookingCom.url)

        // Other known booking-site export paths without a .ics extension work too.
        val airbnbExport = CalendarLinkClassifier.classify("https://www.airbnb.com/calendar/ical/export")
        assertEquals(CalendarLinkKind.BOOKING_ICAL, airbnbExport.kind)
        assertEquals("Airbnb", airbnbExport.suggestedLabel)
        val agodaExport = CalendarLinkClassifier.classify("https://ycs.agoda.com/ical/export")
        assertEquals(CalendarLinkKind.BOOKING_ICAL, agodaExport.kind)
        assertEquals("Agoda", agodaExport.suggestedLabel)

        // An unknown host with a path that merely contains /ical is still just another URL.
        val nonBooking = CalendarLinkClassifier.classify("https://example.com/ical-guide")
        assertEquals(CalendarLinkKind.OTHER_URL, nonBooking.kind)
        assertNull(nonBooking.suggestedLabel)

        // The old .ics path detection for Airbnb still works.
        val airbnb = CalendarLinkClassifier.classify("https://www.airbnb.co.in/calendar/ical/123.ics?s=abc")
        assertEquals(CalendarLinkKind.BOOKING_ICAL, airbnb.kind)
        assertEquals("Airbnb", airbnb.suggestedLabel)
    }

    @Test
    fun otherHttpLinksAreOtherUrl() {
        val result = CalendarLinkClassifier.classify("https://example.com/calendar")
        assertEquals(CalendarLinkKind.OTHER_URL, result.kind)
        assertEquals("https://example.com/calendar", result.url)
        assertEquals("example.com", result.host)
        assertNull(result.suggestedLabel)
        assertTrue(result.isUrl)
        // Google Calendar page (not an iCal feed) is just another URL.
        assertEquals(
            CalendarLinkKind.OTHER_URL,
            CalendarLinkClassifier.classify("https://calendar.google.com/calendar/r/settings").kind
        )
    }

    @Test
    fun nonUrlsAreNotAUrl() {
        for (raw in listOf(
            null,
            "",
            "   ",
            "not a url",
            "airbnb.com/calendar/ical/123.ics",
            "ftp://example.com/room.ics",
            "javascript:alert(1)",
            "content://com.example/room.ics",
            "https://example.com/room.ics extra words",
            "room@example.com"
        )) {
            val result = CalendarLinkClassifier.classify(raw)
            assertEquals("Input: $raw", CalendarLinkKind.NOT_A_URL, result.kind)
            assertFalse(result.isUrl)
            assertNull(result.url)
        }
    }

    @Test
    fun trimsWhitespaceAndHandlesUppercaseScheme() {
        val result = CalendarLinkClassifier.classify("  HTTPS://WWW.AIRBNB.COM/calendar/ical/1.ics \n")
        assertEquals(CalendarLinkKind.BOOKING_ICAL, result.kind)
        assertEquals("Airbnb", result.suggestedLabel)
        assertEquals("HTTPS://WWW.AIRBNB.COM/calendar/ical/1.ics", result.url)
    }
}
