package io.github.madebymaybe.homestaydiary.domain

import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.ExternalBlockEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TestHoldPlannerTest {

    private val today = 100L

    private fun booking(
        id: Long = 1,
        unitId: Long? = 1L,
        start: Long,
        end: Long,
        status: BookingStatus = BookingStatus.CONFIRMED,
        guest: String = "Guest",
        notes: String = ""
    ) = BookingEntity(
        id = id,
        unitId = unitId,
        guestName = guest,
        checkInEpochDay = start,
        checkOutEpochDay = end,
        status = status,
        notes = notes
    )

    private fun block(unitId: Long?, start: Long, end: Long, id: Long = 1) = ExternalBlockEntity(
        id = id,
        feedId = 1,
        sourceLabel = "go-mmt",
        unitId = unitId,
        startEpochDay = start,
        endEpochDay = end,
        uid = "uid-$id"
    )

    @Test
    fun newHoldHasExpectedShape() {
        val hold = TestHoldPlanner.newHold(3L, 104L)
        assertEquals(3L, hold.unitId)
        assertEquals("Test hold", hold.guestName)
        assertEquals("", hold.phone)
        assertEquals(104L, hold.checkInEpochDay)
        assertEquals(105L, hold.checkOutEpochDay)
        assertEquals(1, hold.adults)
        assertEquals(0, hold.children)
        assertEquals(0L, hold.totalAmount)
        assertEquals(0L, hold.advanceAmount)
        assertEquals(BookingSource.OTHER, hold.source)
        assertEquals(BookingStatus.TENTATIVE, hold.status)
        assertEquals("Test hold created by Homestay Diary to check go-mmt sync. Safe to delete.", hold.notes)
        assertTrue(TestHoldPlanner.isTestHold(hold))
        // The notes marker is stable even if the guest name or the rest of the note is edited.
        assertTrue(TestHoldPlanner.isTestHold(hold.copy(guestName = "Other")))
        assertTrue(TestHoldPlanner.isTestHold(hold.copy(notes = "Test hold created by Homestay Diary \u2014 edited")))
        assertFalse(TestHoldPlanner.isTestHold(hold.copy(notes = "Other")))
        assertFalse(TestHoldPlanner.isTestHold(hold.copy(notes = "")))
    }

    @Test
    fun choosesTomorrowWhenFree() {
        assertEquals(today + 1, TestHoldPlanner.findFreeNight(1L, today, emptyList(), emptyList()))
    }

    @Test
    fun skipsBookingsHoldsAndBlocksAndChecksWholeVilla() {
        val bookings = listOf(
            // Busy tomorrow in this room.
            booking(id = 1, unitId = 1L, start = today + 1, end = today + 2),
            // A hold (TENTATIVE) for day +2 also blocks.
            booking(id = 2, unitId = 1L, start = today + 2, end = today + 3, status = BookingStatus.TENTATIVE),
            // A cancelled booking never blocks.
            booking(id = 3, unitId = 1L, start = today + 3, end = today + 4, status = BookingStatus.CANCELLED)
        )
        val blocks = listOf(
            // External block for day +3 in this room.
            block(id = 1, unitId = 1L, start = today + 3, end = today + 4)
        )
        assertEquals(today + 4, TestHoldPlanner.findFreeNight(1L, today, bookings, blocks))

        // Whole-villa booking and block cover every room.
        val wholeVilla = listOf(
            booking(id = 10, unitId = null, start = today + 1, end = today + 2),
            booking(id = 11, unitId = null, start = today + 2, end = today + 3),
            booking(id = 12, unitId = 1L, start = today + 3, end = today + 4)
        )
        val wholeVillaBlocks = listOf(
            block(id = 10, unitId = null, start = today + 3, end = today + 4),
            block(id = 11, unitId = null, start = today + 4, end = today + 5)
        )
        assertEquals(today + 5, TestHoldPlanner.findFreeNight(1L, today, wholeVilla, wholeVillaBlocks))
        // Room 2 also skips whole-villa bookings/blocks even though the room booking is for Room 1.
        assertEquals(today + 5, TestHoldPlanner.findFreeNight(2L, today, wholeVilla, wholeVillaBlocks))

        // Blocks and bookings for another room do not block this room.
        val otherRoomOnly = listOf(booking(id = 20, unitId = 2L, start = today + 1, end = today + 4))
        val otherRoomBlocks = listOf(block(id = 20, unitId = 2L, start = today + 1, end = today + 4))
        assertEquals(today + 1, TestHoldPlanner.findFreeNight(1L, today, otherRoomOnly, otherRoomBlocks))
    }

    @Test
    fun bookingEndingTomorrowMorningDoesNotBlockTomorrowNight() {
        // Half-open intervals: a checkout on tomorrow leaves tomorrow night free.
        val bookings = listOf(booking(id = 1, unitId = 1L, start = today - 2, end = today + 1))
        assertEquals(today + 1, TestHoldPlanner.findFreeNight(1L, today, bookings, emptyList()))
    }

    @Test
    fun returnsNullWhenNoFreeNightInTheNextTwoWeeks() {
        // One long booking covers all 14 candidate nights (today+1 .. today+14).
        val bookings = listOf(booking(id = 1, unitId = 1L, start = today + 1, end = today + 15))
        assertNull(TestHoldPlanner.findFreeNight(1L, today, bookings, emptyList()))

        // Last candidate night in the window is tomorrow + 13 = today + 14.
        val almostAll = listOf(booking(id = 1, unitId = 1L, start = today + 1, end = today + 14))
        assertEquals(today + 14, TestHoldPlanner.findFreeNight(1L, today, almostAll, emptyList()))

        // A booking that covers the whole window in another room does not block this room.
        val otherRoomAll = listOf(booking(id = 1, unitId = 2L, start = today + 1, end = today + 15))
        assertEquals(today + 1, TestHoldPlanner.findFreeNight(1L, today, otherRoomAll, emptyList()))

        val fullyBlockedByBlocks = listOf(block(id = 1, unitId = null, start = today + 1, end = today + 15))
        assertNull(TestHoldPlanner.findFreeNight(1L, today, emptyList(), fullyBlockedByBlocks))
    }

    @Test
    fun activeTestHoldIsFoundForTheSameRoomOnlyAndIgnoresCancelled() {
        val hold = TestHoldPlanner.newHold(1L, today + 2).copy(id = 7, status = BookingStatus.CONFIRMED)
        assertNotNull(TestHoldPlanner.activeTestHoldForRoom(1L, listOf(hold), today))
        assertEquals(7L, TestHoldPlanner.activeTestHoldForRoom(1L, listOf(hold), today)?.id)
        assertNull(TestHoldPlanner.activeTestHoldForRoom(2L, listOf(hold), today))
        assertNull(TestHoldPlanner.activeTestHoldForRoom(1L, listOf(hold.copy(status = BookingStatus.CANCELLED)), today))
        assertNull(
            TestHoldPlanner.activeTestHoldForRoom(
                1L, listOf(booking(id = 1, unitId = 1L, start = today + 1, end = today + 2)), today
            )
        )
        // A test hold in another room does not stop Room 1 from getting its own.
        val room2Hold = TestHoldPlanner.newHold(2L, today + 1)
        assertNull(TestHoldPlanner.activeTestHoldForRoom(1L, listOf(room2Hold), today))
        // A guest-name edit in a calendar still leaves the hold recognisable through its notes marker.
        assertNotNull(TestHoldPlanner.activeTestHoldForRoom(1L, listOf(hold.copy(guestName = "Renamed in Google")), today))
    }

    @Test
    fun pastTestHoldsAreIgnoredSoANewHoldCanBeSent() {
        // Ends today (checkOut <= today): past, not active.
        val past = TestHoldPlanner.newHold(1L, today - 1).copy(id = 9)
        assertNull(TestHoldPlanner.activeTestHoldForRoom(1L, listOf(past), today))
        // Ends tomorrow: still active today.
        val current = TestHoldPlanner.newHold(1L, today).copy(id = 10, checkOutEpochDay = today + 1)
        assertNotNull(TestHoldPlanner.activeTestHoldForRoom(1L, listOf(current), today))
        // Ignored past hold does not block the free-night search from covering future days only.
        assertEquals(
            today + 1,
            TestHoldPlanner.findFreeNight(1L, today, listOf(past), emptyList())
        )
    }
}
