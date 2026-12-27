package io.github.madebymaybe.homestaydiary.sync

import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.domain.BookingSource
import io.github.madebymaybe.homestaydiary.domain.BookingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BookingSyncTest {

    private fun day(year: Int, month: Int, date: Int): Long = LocalDate.of(year, month, date).toEpochDay()

    private fun sample(
        id: Long = 12,
        guest: String = "Ramesh Patil",
        unitId: Long? = 1L,
        start: Long = day(2026, 12, 26),
        end: Long = day(2026, 12, 28),
        status: BookingStatus = BookingStatus.CONFIRMED,
        total: Long = 5000,
        advance: Long = 2000,
        adults: Int = 2,
        children: Int = 1,
        source: BookingSource = BookingSource.CALL,
        notes: String = "Late arrival",
        phone: String = "98765 43210"
    ) = BookingEntity(
        id = id,
        unitId = unitId,
        guestName = guest,
        phone = phone,
        checkInEpochDay = start,
        checkOutEpochDay = end,
        adults = adults,
        children = children,
        totalAmount = total,
        advanceAmount = advance,
        source = source,
        status = status,
        notes = notes
    )

    @Test
    fun encodedDescriptionHasExpectedHumanLinesAndFooter() {
        val text = BookingSync.encodeDescription(sample())
        assertTrue(text.contains("Phone: 98765 43210"))
        assertTrue(text.contains("Check-in: 2026-12-26"))
        assertTrue(text.contains("Check-out: 2026-12-28 (2 nights)"))
        assertTrue(text.contains("Guests: 2 adults, 1 child"))
        assertTrue(text.contains("Total: Rs 5000, Advance: Rs 2000, Balance: Rs 3000"))
        assertTrue(text.contains("Source: Call"))
        assertTrue(text.contains("Notes: Late arrival"))
        assertTrue(text.contains("--- homestay diary ---"))
        assertTrue(
            text.contains(
                "hd:v1;id=12;in=2026-12-26;out=2026-12-28;status=CONFIRMED;total=5000;advance=2000;adults=2;children=1;source=CALL"
            )
        )
    }

    @Test
    fun encodeParseRoundTripKeepsEveryField() {
        val booking = sample()
        val parsed = BookingSync.parseDescription(BookingSync.encodeDescription(booking))
        assertEquals(12L, parsed.bookingId)
        assertEquals("98765 43210", parsed.phone)
        assertEquals(day(2026, 12, 26), parsed.checkInEpochDay)
        assertEquals(day(2026, 12, 28), parsed.checkOutEpochDay)
        assertEquals(BookingStatus.CONFIRMED, parsed.status)
        assertEquals(5000L, parsed.totalAmount)
        assertEquals(2000L, parsed.advanceAmount)
        assertEquals(2, parsed.adults)
        assertEquals(1, parsed.children)
        assertEquals(BookingSource.CALL, parsed.source)
        assertEquals("Late arrival", parsed.notes)
    }

    @Test
    fun roundTripForWholeVillaHoldWithOtherSource() {
        val booking = sample(
            id = 99,
            guest = "Anita",
            unitId = null,
            start = day(2027, 1, 31),
            end = day(2027, 2, 2),
            status = BookingStatus.TENTATIVE,
            total = 12000,
            advance = 6000,
            adults = 4,
            children = 0,
            source = BookingSource.BOOKING_COM,
            notes = "",
            phone = ""
        )
        val text = BookingSync.encodeDescription(booking)
        assertTrue(text.contains("Check-out: 2027-02-02 (2 nights)"))
        assertTrue(text.contains("Guests: 4 adults, 0 children"))
        assertTrue(text.contains("hd:v1;id=99;in=2027-01-31;out=2027-02-02;status=TENTATIVE;total=12000;advance=6000;adults=4;children=0;source=BOOKING_COM"))
        val parsed = BookingSync.parseDescription(text)
        assertEquals(99L, parsed.bookingId)
        assertEquals(BookingStatus.TENTATIVE, parsed.status)
        assertEquals(BookingSource.BOOKING_COM, parsed.source)
        assertEquals(0, parsed.children)
        assertEquals("", parsed.notes)
        assertEquals("", parsed.phone)
    }

    @Test
    fun singularNightPaxWording() {
        val text = BookingSync.encodeDescription(sample(start = day(2026, 12, 26), end = day(2026, 12, 27), adults = 1, children = 1))
        assertTrue(text.contains("(1 night)"))
        assertTrue(text.contains("Guests: 1 adult, 1 child"))
    }

    @Test
    fun notesAreNormalisedToASingleLine() {
        val booking = sample(notes = "Late   arrival\n\nat 11 pm")
        val parsed = BookingSync.parseDescription(BookingSync.encodeDescription(booking))
        assertEquals("Late arrival at 11 pm", parsed.notes)
        assertEquals(BookingSync.snapshotOf(booking).signature(), BookingSync.snapshotOf(booking.copy(notes = " Late arrival at 11 pm ")).signature())
    }

    @Test
    fun missingOrEmptyDescriptionYieldsAllNulls() {
        val a = BookingSync.parseDescription(null)
        assertNull(a.bookingId)
        assertNull(a.status)
        val b = BookingSync.parseDescription("")
        assertNull(b.phone)
        assertNull(b.totalAmount)
        val c = BookingSync.parseDescription("Just some random text")
        assertNull(c.bookingId)
        assertNull(c.phone)
    }

    @Test
    fun unknownFooterKeysAndReorderedKeysAreTolerated() {
        val text = "Phone: 9000000000\n" +
            "Total: Rs 2,500, Advance: Rs 500, Balance: Rs 2,000\n" +
            "Source: Airbnb\n" +
            "Notes: Pool view\n\n" +
            "--- homestay diary ---\n" +
            "hd:v1;future=ignored;source=AIRBNB;children=2;total=2500;id=7;status=HOLD;advance=500;adults=3;unknownKey=1;in=2026-02-01;out=2026-02-04\n"
        val parsed = BookingSync.parseDescription(text)
        assertEquals(7L, parsed.bookingId)
        assertEquals(BookingStatus.TENTATIVE, parsed.status)
        assertEquals(2500L, parsed.totalAmount)
        assertEquals(500L, parsed.advanceAmount)
        assertEquals(3, parsed.adults)
        assertEquals(2, parsed.children)
        assertEquals(BookingSource.AIRBNB, parsed.source)
        assertEquals("9000000000", parsed.phone)
        assertEquals("Pool view", parsed.notes)
        assertEquals(day(2026, 2, 1), parsed.checkInEpochDay)
        assertEquals(day(2026, 2, 4), parsed.checkOutEpochDay)
    }

    @Test
    fun footerWinsOverHumanLines() {
        val text = "Total: Rs 9999, Advance: Rs 1\n" +
            "Source: Call\n\n" +
            "hd:v1;id=3;in=2026-12-26;out=2026-12-28;status=CONFIRMED;total=5000;advance=1000;adults=2;children=0;source=WHATSAPP"
        val parsed = BookingSync.parseDescription(text)
        assertEquals(5000L, parsed.totalAmount)
        assertEquals(1000L, parsed.advanceAmount)
        assertEquals(BookingSource.WHATSAPP, parsed.source)
    }

    @Test
    fun humanOnlyDescriptionWithoutFooterIsParsedTolerantly() {
        val text = "Phone: 9876500000\nCheck-in: 2026-12-26\nCheck-out: 2026-12-28 (2 nights)\n" +
            "Guests: 2 adults, 1 child\nTotal: Rs 5000, Advance: Rs 2000, Balance: Rs 3000\nSource: MakeMyTrip\nNotes: Needs extra bed"
        val parsed = BookingSync.parseDescription(text)
        assertNull(parsed.bookingId)
        assertNull(parsed.status)
        assertEquals("9876500000", parsed.phone)
        assertEquals(5000L, parsed.totalAmount)
        assertEquals(2000L, parsed.advanceAmount)
        assertEquals(2, parsed.adults)
        assertEquals(1, parsed.children)
        assertEquals(BookingSource.MAKEMYTRIP, parsed.source)
        assertEquals("Needs extra bed", parsed.notes)
    }

    @Test
    fun malformedFooterValuesAreIgnoredNotFatal() {
        val text = "Phone: 12345\n\nhd:v1;id=abc;in=not-a-date;out=2026-13-99;status=MAYBE;total=xx;advance=;adults=two;children=;source=UNKNOWN"
        val parsed = BookingSync.parseDescription(text)
        assertNull(parsed.bookingId)
        assertNull(parsed.checkInEpochDay)
        assertNull(parsed.checkOutEpochDay)
        assertNull(parsed.status)
        assertNull(parsed.totalAmount)
        assertNull(parsed.advanceAmount)
        assertNull(parsed.adults)
        assertNull(parsed.children)
        assertNull(parsed.source)
        assertEquals("12345", parsed.phone)
    }

    @Test
    fun footerWithoutAnyKeysStillYieldsEmptyParsedFooter() {
        val parsed = BookingSync.parseDescription("hello\n\nhd:v1")
        assertNull(parsed.bookingId)
    }

    // ------------------------------------------------------------ titles

    @Test
    fun titleForUsesGuestAndUnitOrWholeVilla() {
        assertEquals("Ramesh \u00B7 Room 1", BookingSync.titleFor("Ramesh", BookingStatus.CONFIRMED, "Room 1"))
        assertEquals("Ramesh \u00B7 Whole Villa", BookingSync.titleFor("Ramesh", BookingStatus.CONFIRMED, null))
        assertEquals("Ramesh \u00B7 Whole Villa", BookingSync.titleFor("Ramesh", BookingStatus.CONFIRMED, "   "))
    }

    @Test
    fun blankGuestTitleUsesHoldForTentativeAndGuestOtherwise() {
        assertEquals("Hold \u00B7 Room 2", BookingSync.titleFor("", BookingStatus.TENTATIVE, "Room 2"))
        assertEquals("Guest \u00B7 Room 2", BookingSync.titleFor("   ", BookingStatus.CONFIRMED, "Room 2"))
    }

    @Test
    fun guestAndUnitSuffixAreParsedFromTitle() {
        assertEquals("Ramesh Patil", BookingSync.guestFromTitle("Ramesh Patil \u00B7 Room 2", BookingStatus.CONFIRMED))
        assertEquals("Room 2", BookingSync.unitSuffixFromTitle("Ramesh Patil \u00B7 Room 2"))
        assertEquals("Whole Villa", BookingSync.unitSuffixFromTitle("Ramesh \u00B7 Whole Villa"))
        assertNull(BookingSync.unitSuffixFromTitle("Ramesh only"))
        assertEquals("Ramesh only", BookingSync.guestFromTitle("Ramesh only", BookingStatus.CONFIRMED))
        assertEquals("Guest", BookingSync.guestFromTitle(" \u00B7 Room 1", BookingStatus.CONFIRMED))
        assertEquals("Hold", BookingSync.guestFromTitle(" \u00B7 Room 1", BookingStatus.TENTATIVE))
        assertEquals("Guest", BookingSync.guestFromTitle(null, BookingStatus.CONFIRMED))
    }

    // -------------------------------------------------------- signatures

    @Test
    fun signatureIsStableAndIgnoresUnsyncedFields() {
        val a = sample()
        val b = sample().copy(calendarEventId = 555, calendarEventUid = "uid", createdAt = 111, updatedAt = 222, dirty = false, lastSyncedSignature = "old")
        assertEquals(BookingSync.signatureOf(a), BookingSync.signatureOf(b))
        assertEquals(BookingSync.signatureOf(a), BookingSync.snapshotOf(a).signature())
    }

    @Test
    fun signatureChangesWhenAnySyncedFieldChanges() {
        val base = BookingSync.signatureOf(sample())
        val variants = listOf(
            sample(guest = "Ramesh P"),
            sample(unitId = 2L),
            sample(unitId = null),
            sample(start = day(2026, 12, 27)),
            sample(end = day(2026, 12, 29)),
            sample(status = BookingStatus.TENTATIVE),
            sample(status = BookingStatus.CANCELLED),
            sample(total = 5001),
            sample(advance = 2001),
            sample(adults = 3),
            sample(children = 0),
            sample(source = BookingSource.WHATSAPP),
            sample(notes = "Early arrival"),
            sample(phone = "9000000000")
        )
        variants.forEach { variant ->
            assertNotEquals("Signature should differ for $variant", base, BookingSync.signatureOf(variant))
        }
    }

    @Test
    fun signatureNormalisesEquivalentRepresentations() {
        val a = sample(notes = "Late  arrival ", phone = " 98765 43210 ", guest = " Ramesh Patil ")
        val b = sample(notes = "Late arrival", phone = "98765 43210", guest = "Ramesh Patil")
        assertEquals(BookingSync.signatureOf(a), BookingSync.signatureOf(b))
        // Advance above total is clamped, so it matches an advance equal to the total.
        assertEquals(
            BookingSync.signatureOf(sample(total = 5000, advance = 5000)),
            BookingSync.signatureOf(sample(total = 5000, advance = 9000))
        )
        // Blank guest on a hold is signed as "Hold", exactly what the calendar title contains.
        assertEquals(
            BookingSync.signatureOf(sample(guest = "Hold", status = BookingStatus.TENTATIVE)),
            BookingSync.signatureOf(sample(guest = "", status = BookingStatus.TENTATIVE))
        )
    }

    @Test
    fun signatureRoundTripsThroughEncodedDescription() {
        val booking = sample(id = 42, guest = "Sita Devi", notes = "Extra  bed", phone = "+91 98765 43210")
        val parsed = BookingSync.parseDescription(BookingSync.encodeDescription(booking))
        val rebuilt = BookingSync.snapshotOf(booking).copy(
            guestName = BookingSync.guestFromTitle("Sita Devi \u00B7 Room 1", BookingStatus.CONFIRMED),
            checkInEpochDay = parsed.checkInEpochDay ?: -1,
            checkOutEpochDay = parsed.checkOutEpochDay ?: -1,
            status = parsed.status ?: BookingStatus.CANCELLED,
            totalAmount = parsed.totalAmount ?: -1,
            advanceAmount = parsed.advanceAmount ?: -1,
            adults = parsed.adults ?: -1,
            children = parsed.children ?: -1,
            source = parsed.source ?: BookingSource.OTHER,
            phone = parsed.phone ?: "",
            notes = parsed.notes ?: ""
        ).signature()
        assertEquals(BookingSync.signatureOf(booking), rebuilt)
        assertFalse(BookingSync.encodeDescription(booking).contains("hd:v1;id=0"))
    }

    // ------------------------------------------------ titles with " · " in the guest name

    @Test
    fun guestNameContainingSeparatorIsNotTruncated() {
        val title = "Ramesh \u00B7 Family \u00B7 Room 2"
        // Without unit knowledge the suffix is taken after the LAST separator.
        val plain = BookingSync.parseTitle(title, emptyList(), BookingStatus.CONFIRMED)
        assertEquals("Ramesh \u00B7 Family", plain.guestName)
        assertEquals("Room 2", plain.unitSuffix)

        // With known rooms the longest matching room name wins.
        val known = BookingSync.parseTitle(title, listOf("Room 1", "Room 2"), BookingStatus.CONFIRMED)
        assertEquals("Ramesh \u00B7 Family", known.guestName)
        assertEquals("Room 2", known.unitSuffix)
    }

    @Test
    fun longestKnownUnitNameWinsWhenUnitNameAlsoContainsSeparator() {
        val title = "Ramesh \u00B7 Suite \u00B7 Room 2"
        val units = listOf("Room 2", "Suite \u00B7 Room 2")
        val parsed = BookingSync.parseTitle(title, units, BookingStatus.CONFIRMED)
        assertEquals("Ramesh", parsed.guestName)
        assertEquals("Suite \u00B7 Room 2", parsed.unitSuffix)
    }

    @Test
    fun repeatedSeparatorsKeepAllButTheResolvedSuffix() {
        val parsed = BookingSync.parseTitle("A \u00B7 B \u00B7 C \u00B7 Room 1", listOf("Room 1"), BookingStatus.CONFIRMED)
        assertEquals("A \u00B7 B \u00B7 C", parsed.guestName)
        assertEquals("Room 1", parsed.unitSuffix)
    }

    @Test
    fun titleGuestsWithSeparatorStillNormalizeBlankAndHold() {
        val hold = BookingSync.parseTitle("\u00B7 Whole Villa", emptyList(), BookingStatus.TENTATIVE)
        assertEquals("Hold", hold.guestName)
        assertEquals("Whole Villa", hold.unitSuffix)

        val blankGuest = BookingSync.parseTitle(" \u00B7 Room 1", listOf("Room 1"), BookingStatus.CONFIRMED)
        assertEquals("Guest", blankGuest.guestName)
        assertEquals("Room 1", blankGuest.unitSuffix)

        // With no known units the suffix comes from the last separator, so "Family" is treated as
        // the suffix here; a real room named "Family" (or "Room 2") lets the longer guest name win.
        val unknownSuffix = BookingSync.parseTitle("Ramesh \u00B7 Family", emptyList(), BookingStatus.CONFIRMED)
        assertEquals("Ramesh", unknownSuffix.guestName)
        assertEquals("Family", unknownSuffix.unitSuffix)
        assertEquals("Ramesh", BookingSync.guestFromTitle("Ramesh \u00B7 Family", BookingStatus.CONFIRMED))

        val knownSuffix = BookingSync.parseTitle("Ramesh \u00B7 Family \u00B7 Family", listOf("Family"), BookingStatus.CONFIRMED)
        assertEquals("Ramesh \u00B7 Family", knownSuffix.guestName)
        assertEquals("Family", knownSuffix.unitSuffix)
    }

    @Test
    fun titleWithWholeVillaSuffixIsMatchedRegardlessOfCase() {
        val parsed = BookingSync.parseTitle("Ramesh \u00B7 whole villa", listOf("Room 1"), BookingStatus.CONFIRMED)
        assertEquals("Ramesh", parsed.guestName)
        assertEquals("Whole Villa", parsed.unitSuffix)
    }

    @Test
    fun unknownSuffixFallsBackToLastSeparator() {
        val parsed = BookingSync.parseTitle("Ramesh \u00B7 Family \u00B7 Cottage 3", listOf("Room 1", "Room 2"), BookingStatus.CONFIRMED)
        assertEquals("Ramesh \u00B7 Family", parsed.guestName)
        assertEquals("Cottage 3", parsed.unitSuffix)
    }

    @Test
    fun privacyTitleIsBookedWithRoomOrWholeVilla() {
        assertEquals("Booked \u00B7 Room 1", BookingSync.privacyTitleFor(sample(), "Room 1"))
        assertEquals("Booked \u00B7 Whole Villa", BookingSync.privacyTitleFor(sample(unitId = null), null))
        // Holds keep the same privacy title; status is carried by availability/footer.
        assertEquals("Booked \u00B7 Room 2", BookingSync.privacyTitleFor(sample(status = BookingStatus.TENTATIVE), "Room 2"))
    }

    @Test
    fun privacyFooterHasOnlyIdDatesAndStatus() {
        val booking = sample()
        assertEquals(
            "hd:v1;id=12;in=2026-12-26;out=2026-12-28;status=CONFIRMED",
            BookingSync.privacyFooter(booking)
        )
        val description = BookingSync.encodePrivateDescription(booking)
        assertFalse(description.contains("Ramesh"))
        assertFalse(description.contains("98765"))
        assertFalse(description.contains("Phone:"))
        assertFalse(description.contains("Notes:"))
        assertFalse(description.contains("Total:"))
        assertFalse(description.contains("Guests:"))
        assertFalse(description.contains("Source:"))
        assertFalse(description.contains("total="))
        assertFalse(description.contains("advance="))
        assertTrue(description.contains("hd:v1;id=12;in=2026-12-26;out=2026-12-28;status=CONFIRMED"))
    }

    @Test
    fun privacyDescriptionParsesBackToIdDatesAndStatusWithOtherFieldsMissing() {
        val booking = sample(status = BookingStatus.TENTATIVE)
        val parsed = BookingSync.parseDescription(BookingSync.encodePrivateDescription(booking))
        assertEquals(12L, parsed.bookingId)
        assertEquals(day(2026, 12, 26), parsed.checkInEpochDay)
        assertEquals(day(2026, 12, 28), parsed.checkOutEpochDay)
        assertEquals(BookingStatus.TENTATIVE, parsed.status)
        assertNull(parsed.totalAmount)
        assertNull(parsed.advanceAmount)
        assertNull(parsed.adults)
        assertNull(parsed.children)
        assertNull(parsed.source)
        assertNull(parsed.phone)
        assertNull(parsed.notes)
    }

    @Test
    fun privacyTitleParsesBackToPlaceholderGuestAndRoomSuffix() {
        val parsed = BookingSync.parseTitle("Booked \u00B7 Room 1", listOf("Room 1", "Room 2"), BookingStatus.CONFIRMED)
        assertEquals(BookingSync.PRIVACY_GUEST, parsed.guestName)
        assertEquals("Booked", parsed.guestName)
        assertEquals("Room 1", parsed.unitSuffix)
    }

    @Test
    fun privacyPlaceholderNeedsBookedTitleAndMinimalFooterWithNoHumanLines() {
        val booking = sample()
        val minimalParsed = BookingSync.parseDescription(BookingSync.encodePrivateDescription(booking))
        assertTrue(BookingSync.isPrivacyPlaceholder("Booked", minimalParsed))
        assertTrue(BookingSync.isPrivacyPlaceholder("booked", minimalParsed)) // case-insensitive
        assertFalse(BookingSync.isPrivacyPlaceholder("Ramesh", minimalParsed))
        assertFalse(BookingSync.isPrivacyPlaceholder(null, minimalParsed))

        // A real guest literally named "Booked" with full details is NOT a placeholder.
        val fullParsed = BookingSync.parseDescription(BookingSync.encodeDescription(booking.copy(guestName = "Booked")))
        assertFalse(BookingSync.isPrivacyPlaceholder("Booked", fullParsed))

        // Any single full-detail field (human line or footer field) breaks the placeholder match.
        assertFalse(BookingSync.isPrivacyPlaceholder("Booked", minimalParsed.copy(phone = "98765 43210")))
        assertFalse(BookingSync.isPrivacyPlaceholder("Booked", minimalParsed.copy(notes = "")))
        assertFalse(BookingSync.isPrivacyPlaceholder("Booked", minimalParsed.copy(totalAmount = 5000)))
        assertFalse(BookingSync.isPrivacyPlaceholder("Booked", minimalParsed.copy(advanceAmount = 2000)))
        assertFalse(BookingSync.isPrivacyPlaceholder("Booked", minimalParsed.copy(adults = 2)))
        assertFalse(BookingSync.isPrivacyPlaceholder("Booked", minimalParsed.copy(children = 0)))
        assertFalse(BookingSync.isPrivacyPlaceholder("Booked", minimalParsed.copy(source = BookingSource.CALL)))

        // A human line without a footer field (for example a Phone line) also breaks the match.
        val withPhoneLine = BookingSync.parseDescription(
            "Phone: 98765 43210\n\n" + BookingSync.encodePrivateDescription(booking)
        )
        assertFalse(BookingSync.isPrivacyPlaceholder("Booked", withPhoneLine))
    }
}
