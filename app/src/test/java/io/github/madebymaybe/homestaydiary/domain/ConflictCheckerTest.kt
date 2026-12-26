package io.github.madebymaybe.homestaydiary.domain

import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.ExternalBlockEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConflictCheckerTest {
    private val unitNames = mapOf(1L to "Room 1", 2L to "Room 2")

    private fun booking(
        id: Long = 0,
        unitId: Long? = 1L,
        start: Long = 100,
        end: Long = 102,
        status: BookingStatus = BookingStatus.CONFIRMED,
        guest: String = "Ramesh"
    ) = BookingEntity(
        id = id,
        unitId = unitId,
        guestName = guest,
        checkInEpochDay = start,
        checkOutEpochDay = end,
        status = status
    )

    private fun block(
        feedId: Long? = 1L,
        unitId: Long? = 1L,
        start: Long = 100,
        end: Long = 102,
        source: String = "go-mmt"
    ) = ExternalBlockEntity(
        feedId = feedId,
        sourceLabel = source,
        unitId = unitId,
        startEpochDay = start,
        endEpochDay = end,
        uid = "uid-$start-$end-$unitId"
    )

    private fun conflicts(
        candidate: BookingEntity,
        exclude: Long? = null,
        bookings: List<BookingEntity> = emptyList(),
        blocks: List<ExternalBlockEntity> = emptyList()
    ) = ConflictChecker.findConflicts(candidate, exclude, bookings, blocks, unitNames)

    @Test
    fun backToBackStaysDoNotOverlap() {
        // Half-open intervals: checkout on the same day another guest checks in is fine.
        val existing = booking(id = 1, start = 100, end = 102)
        val next = booking(start = 102, end = 104)
        assertTrue(conflicts(next, bookings = listOf(existing)).isEmpty())
    }

    @Test
    fun partialOverlapConflicts() {
        val existing = booking(id = 1, start = 100, end = 102)
        val candidate = booking(start = 101, end = 103)
        val result = conflicts(candidate, bookings = listOf(existing))
        assertEquals(1, result.size)
        assertEquals(Conflict.Kind.BOOKING, result[0].kind)
        assertEquals("Ramesh", result[0].label)
        assertEquals("Room 1", result[0].unitLabel)
    }

    @Test
    fun sameDatesSameRoomConflict() {
        val existing = booking(id = 1, unitId = 1L)
        assertFalse(conflicts(booking(unitId = 1L), bookings = listOf(existing)).isEmpty())
    }

    @Test
    fun overlappingDatesInDifferentRoomsDoNotConflict() {
        val existing = booking(id = 1, unitId = 1L)
        assertTrue(conflicts(booking(unitId = 2L), bookings = listOf(existing)).isEmpty())
    }

    @Test
    fun wholeVillaCandidateConflictsWithEveryRoom() {
        val existing = booking(id = 1, unitId = 2L, guest = "Sita")
        val result = conflicts(booking(unitId = null, guest = "Whole house"), bookings = listOf(existing))
        assertEquals(1, result.size)
        assertEquals("Sita", result[0].label)
        assertEquals("Room 2", result[0].unitLabel)
    }

    @Test
    fun roomCandidateConflictsWithWholeVillaBooking() {
        val existing = booking(id = 1, unitId = null, guest = "Wedding group")
        val result = conflicts(booking(unitId = 1L), bookings = listOf(existing))
        assertEquals(1, result.size)
        assertEquals("Whole Villa", result[0].unitLabel)
    }

    @Test
    fun cancelledBookingsAreIgnored() {
        val cancelled = booking(id = 1, status = BookingStatus.CANCELLED)
        assertTrue(conflicts(booking(), bookings = listOf(cancelled)).isEmpty())
        // A cancelled candidate can never conflict either.
        val existing = booking(id = 2)
        assertTrue(conflicts(booking(status = BookingStatus.CANCELLED), bookings = listOf(existing)).isEmpty())
    }

    @Test
    fun tentativeHoldConflictsLikeAnyActiveBooking() {
        val hold = booking(id = 1, status = BookingStatus.TENTATIVE, guest = "")
        val result = conflicts(booking(), bookings = listOf(hold))
        assertEquals(1, result.size)
        assertEquals("A hold", result[0].label)
    }

    @Test
    fun editingExcludesTheBookingItself() {
        val own = booking(id = 5, start = 100, end = 102, guest = "Ramesh")
        val other = booking(id = 6, start = 101, end = 103, guest = "Sita")
        // Without exclusion the booking clashes with itself.
        assertEquals(2, conflicts(own.copy(checkInEpochDay = 101, checkOutEpochDay = 103), bookings = listOf(own, other)).size)
        // With exclusion it only clashes with the other booking.
        val result = conflicts(own.copy(checkInEpochDay = 101, checkOutEpochDay = 103), exclude = 5L, bookings = listOf(own, other))
        assertEquals(1, result.size)
        assertEquals("Sita", result[0].label)
    }

    @Test
    fun editingOwnDatesDoesNotConflictWithItself() {
        val own = booking(id = 5, start = 100, end = 102)
        assertTrue(conflicts(own.copy(checkInEpochDay = 100, checkOutEpochDay = 103), exclude = 5L, bookings = listOf(own)).isEmpty())
    }

    @Test
    fun externalBlockForSameRoomConflicts() {
        val result = conflicts(booking(unitId = 1L), blocks = listOf(block(unitId = 1L, source = "go-mmt")))
        assertEquals(1, result.size)
        assertEquals(Conflict.Kind.EXTERNAL_BLOCK, result[0].kind)
        assertEquals("go-mmt", result[0].label)
        assertEquals("Room 1", result[0].unitLabel)
    }

    @Test
    fun externalBlockForOtherRoomDoesNotConflict() {
        assertTrue(conflicts(booking(unitId = 1L), blocks = listOf(block(unitId = 2L))).isEmpty())
    }

    @Test
    fun wholeVillaExternalBlockConflictsWithEveryRoom() {
        val result = conflicts(booking(unitId = 2L), blocks = listOf(block(unitId = null, source = "Airbnb")))
        assertEquals(1, result.size)
        assertEquals("Whole Villa", result[0].unitLabel)
        assertEquals("Airbnb", result[0].label)
    }

    @Test
    fun wholeVillaCandidateConflictsWithAnyExternalBlock() {
        val result = conflicts(booking(unitId = null), blocks = listOf(block(unitId = 1L), block(unitId = 2L, source = "mmt")))
        assertEquals(2, result.size)
        assertTrue(result.any { it.label == "go-mmt" })
        assertTrue(result.any { it.label == "mmt" })
    }

    @Test
    fun deviceCalendarBlockWithNullFeedIdConflictsAsWholeVilla() {
        val deviceBlock = block(feedId = null, unitId = null, source = "Family calendar")
        val roomBooking = conflicts(booking(unitId = 1L), blocks = listOf(deviceBlock))
        assertEquals(1, roomBooking.size)
        assertEquals("Family calendar", roomBooking[0].label)
    }

    @Test
    fun externalBlockBoundaryIsHalfOpenToo() {
        val existingBlock = block(start = 100, end = 102)
        assertTrue(conflicts(booking(start = 102, end = 103), blocks = listOf(existingBlock)).isEmpty())
        assertFalse(conflicts(booking(start = 101, end = 102), blocks = listOf(existingBlock)).isEmpty())
    }

    @Test
    fun conflictsAreSortedByStartDate() {
        val b1 = booking(id = 1, unitId = null, start = 110, end = 112, guest = "Late")
        val b2 = booking(id = 2, unitId = 1L, start = 100, end = 101, guest = "Early")
        val result = conflicts(booking(unitId = 1L, start = 100, end = 115), bookings = listOf(b1, b2))
        assertEquals(listOf("Early", "Late"), result.map { it.label })
    }

    @Test
    fun invalidCandidateRangeNeverConflicts() {
        assertTrue(conflicts(booking(start = 102, end = 102), bookings = listOf(booking(id = 1))).isEmpty())
        assertTrue(conflicts(booking(start = 103, end = 102), bookings = listOf(booking(id = 1))).isEmpty())
    }
}
