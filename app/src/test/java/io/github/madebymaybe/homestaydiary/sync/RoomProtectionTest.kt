package io.github.madebymaybe.homestaydiary.sync

import io.github.madebymaybe.homestaydiary.data.IcalFeedEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomProtectionTest {

    private val shared = CalendarSlot(CalendarSlot.SHARED_SLOT_KEY, CalendarSlotKind.SHARED, null, calendarId = 1000L)
    private val room1 = CalendarSlot(CalendarSlot.roomKey(1L), CalendarSlotKind.ROOM, 1L, calendarId = 1001L)
    private val room2 = CalendarSlot(CalendarSlot.roomKey(2L), CalendarSlotKind.ROOM, 2L, calendarId = 1002L)
    private val room2Disconnected = CalendarSlot(CalendarSlot.roomKey(2L), CalendarSlotKind.ROOM, 2L, calendarId = -1L)

    private fun feed(id: Long, unitId: Long?, enabled: Boolean = true) = IcalFeedEntity(
        id = id,
        label = "feed-$id",
        url = "https://example.com/$id.ics",
        unitId = unitId,
        enabled = enabled
    )

    @Test
    fun inboundCountsEnabledFeedsForTheRoomOrWholeVillaOnly() {
        val feeds = listOf(
            feed(1, unitId = 1L),
            feed(2, unitId = 1L, enabled = false),
            feed(3, unitId = null),
            feed(4, unitId = 2L),
            feed(5, unitId = null, enabled = false),
            feed(6, unitId = 1L)
        )
        // Room 1: feeds 1 and 6 (room) + feed 3 (Whole Villa) = 3 enabled.
        assertEquals(3, RoomProtection.enabledFeedCountForRoom(1L, feeds))
        // Room 2: feed 4 (room) + feed 3 (Whole Villa) = 2 enabled.
        assertEquals(2, RoomProtection.enabledFeedCountForRoom(2L, feeds))
        // Another room with no own feed still receives the enabled Whole Villa link.
        assertEquals(1, RoomProtection.enabledFeedCountForRoom(3L, feeds))
        assertEquals(0, RoomProtection.enabledFeedCountForRoom(3L, emptyList()))
        assertEquals(1, RoomProtection.enabledFeedCountForRoom(1L, listOf(feed(1, null))))
        assertEquals(0, RoomProtection.enabledFeedCountForRoom(1L, listOf(feed(1, 2L))))
        assertEquals(0, RoomProtection.enabledFeedCountForRoom(1L, listOf(feed(1, null, enabled = false))))
    }

    @Test
    fun outboundNeedsTheRoomsOwnConnectedSlot() {
        // Shared calendar does not count as sending for a room.
        assertFalse(RoomProtection.statusForRoom(1L, listOf(shared), emptyList()).outbound)
        // Another room's slot does not count.
        assertFalse(RoomProtection.statusForRoom(1L, listOf(room2), emptyList()).outbound)
        // Disconnected room slot does not count.
        assertFalse(RoomProtection.statusForRoom(2L, listOf(shared, room2Disconnected), emptyList()).outbound)
        // The room's own connected slot counts.
        assertTrue(RoomProtection.statusForRoom(1L, listOf(shared, room1), emptyList()).outbound)
        assertTrue(RoomProtection.statusForRoom(2L, listOf(room2), emptyList()).outbound)
    }

    @Test
    fun statusLinesForAllDirectionCombinations() {
        val neither = RoomProtection.statusForRoom(1L, emptyList(), emptyList())
        assertFalse(neither.outbound)
        assertFalse(neither.inbound)
        assertEquals("Sending to go-mmt: Not yet \u2014 connect this room's calendar", neither.outboundLine)
        assertEquals("Receiving from go-mmt: Not yet \u2014 add this room's go-mmt link", neither.inboundLine)
        assertEquals(
            "Not connected either way yet. Use 'Set up go-mmt' to do it step by step.",
            neither.guidance
        )

        val outOnly = RoomProtection.statusForRoom(1L, listOf(room1), emptyList())
        assertTrue(outOnly.outbound)
        assertFalse(outOnly.inbound)
        assertEquals("Sending to go-mmt: Yes \u2014 calendar connected", outOnly.outboundLine)
        assertEquals("Receiving from go-mmt: Not yet \u2014 add this room's go-mmt link", outOnly.inboundLine)
        assertEquals(
            "go-mmt can see your direct bookings, but go-mmt's own bookings won't appear here. " +
                "Add this room's go-mmt export link under Booking website links.",
            outOnly.guidance
        )

        val inOnly = RoomProtection.statusForRoom(1L, emptyList(), listOf(feed(1, 1L)))
        assertFalse(inOnly.outbound)
        assertTrue(inOnly.inbound)
        assertEquals("Sending to go-mmt: Not yet \u2014 connect this room's calendar", inOnly.outboundLine)
        assertEquals("Receiving from go-mmt: Yes \u2014 1 enabled link", inOnly.inboundLine)
        assertEquals(
            "go-mmt's bookings appear here, but your direct bookings aren't sent to go-mmt. " +
                "Connect this room's calendar.",
            inOnly.guidance
        )

        val both = RoomProtection.statusForRoom(
            1L,
            listOf(room1),
            listOf(feed(1, 1L), feed(2, null), feed(3, 1L, enabled = false))
        )
        assertTrue(both.outbound)
        assertTrue(both.inbound)
        assertEquals("Sending to go-mmt: Yes \u2014 calendar connected", both.outboundLine)
        assertEquals("Receiving from go-mmt: Yes \u2014 2 enabled links", both.inboundLine)
        assertNull("No guidance needed when both directions are wired", both.guidance)
    }
}
