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

    private fun mirror(id: Long, name: String, unitId: Long?) = MirroredCalendar(id, name, unitId)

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
        assertEquals(3, RoomProtection.enabledFeedCountForRoom(1L, feeds))
        assertEquals(2, RoomProtection.enabledFeedCountForRoom(2L, feeds))
        assertEquals(1, RoomProtection.enabledFeedCountForRoom(3L, feeds))
        assertEquals(0, RoomProtection.enabledFeedCountForRoom(3L, emptyList()))
        assertEquals(1, RoomProtection.enabledFeedCountForRoom(1L, listOf(feed(1, null))))
        assertEquals(0, RoomProtection.enabledFeedCountForRoom(1L, listOf(feed(1, 2L))))
        assertEquals(0, RoomProtection.enabledFeedCountForRoom(1L, listOf(feed(1, null, enabled = false))))
    }

    @Test
    fun outboundNeedsTheRoomsOwnConnectedSlot() {
        assertFalse(RoomProtection.statusForRoom(1L, listOf(shared), emptyList()).outbound)
        assertFalse(RoomProtection.statusForRoom(1L, listOf(room2), emptyList()).outbound)
        assertFalse(RoomProtection.statusForRoom(2L, listOf(shared, room2Disconnected), emptyList()).outbound)
        assertTrue(RoomProtection.statusForRoom(1L, listOf(shared, room1), emptyList()).outbound)
        assertTrue(RoomProtection.statusForRoom(2L, listOf(room2), emptyList()).outbound)
    }

    @Test
    fun inboundFeedsAndMirrorsBothCountAndWholeVillaCoversEveryRoom() {
        val feeds = listOf(feed(1, 1L), feed(2, null), feed(3, 2L), feed(4, 1L, enabled = false))
        val mirrors = listOf(
            mirror(10, "go-mmt calendar", 1L),
            mirror(11, "Airbnb calendar", null),
            mirror(12, "Room 2 calendar", 2L)
        )

        // Feeds only.
        val feedsOnly = RoomProtection.statusForRoom(1L, emptyList(), feeds)
        assertTrue(feedsOnly.inbound)
        assertEquals(2, feedsOnly.inboundFeedCount)
        assertEquals(0, feedsOnly.inboundMirrorCount)
        assertFalse(feedsOnly.bothRoutes)
        assertEquals(listOf("feed-1", "feed-2 (Whole Villa)"), feedsOnly.inboundFeedLabels)

        // Mirrors only.
        val mirrorsOnly = RoomProtection.statusForRoom(1L, emptyList(), emptyList(), mirrors)
        assertTrue(mirrorsOnly.inbound)
        assertEquals(0, mirrorsOnly.inboundFeedCount)
        assertEquals(2, mirrorsOnly.inboundMirrorCount)
        assertFalse(mirrorsOnly.bothRoutes)
        assertEquals(
            listOf("go-mmt calendar (mirrored calendar)", "Airbnb calendar (mirrored calendar) (Whole Villa)"),
            mirrorsOnly.inboundMirrorLabels
        )

        // Both routes.
        val both = RoomProtection.statusForRoom(1L, emptyList(), feeds, mirrors)
        assertEquals(2, both.inboundFeedCount)
        assertEquals(2, both.inboundMirrorCount)
        assertEquals(4, both.inboundCount)
        assertTrue(both.bothRoutes)
        assertEquals(
            listOf(
                "feed-1",
                "feed-2 (Whole Villa)",
                "go-mmt calendar (mirrored calendar)",
                "Airbnb calendar (mirrored calendar) (Whole Villa)"
            ),
            both.inboundLabels
        )

        // Room 2 gets its own feed/mirror plus the Whole Villa ones.
        val room2Status = RoomProtection.statusForRoom(2L, emptyList(), feeds, mirrors)
        assertEquals(2, room2Status.inboundFeedCount) // feed-3 + feed-2 (Whole Villa)
        assertEquals(2, room2Status.inboundMirrorCount) // Room 2 calendar + Airbnb Whole Villa
        assertTrue(room2Status.inboundLabels.contains("feed-3"))
        assertTrue(room2Status.inboundLabels.contains("Room 2 calendar (mirrored calendar)"))

        // Mapping to another room is ignored.
        val room3Status = RoomProtection.statusForRoom(3L, emptyList(), emptyList(), listOf(mirror(20, "Room 1 mirror", 1L)))
        assertFalse(room3Status.inbound)
        assertEquals(0, room3Status.inboundMirrorCount)
        assertEquals(0, room3Status.inboundCount)
    }

    @Test
    fun summaryLineAndGuidanceForAllDirectionCombinations() {
        val neither = RoomProtection.statusForRoom(1L, emptyList(), emptyList())
        assertFalse(neither.outbound)
        assertFalse(neither.inbound)
        assertEquals("go-mmt sync: not set up yet.", neither.summaryLine)
        assertEquals("Use Set up go-mmt to do it step by step.", neither.guidance)

        val outOnly = RoomProtection.statusForRoom(1L, listOf(room1), emptyList())
        assertTrue(outOnly.outbound)
        assertFalse(outOnly.inbound)
        assertEquals("go-mmt sync: sending only. Receiving is not set up yet.", outOnly.summaryLine)
        assertEquals(
            "Add this room's go-mmt link under Booking website links, or tick the Google calendar " +
                "where you pasted it under Mirror another calendar and map it to this room.",
            outOnly.guidance
        )

        val inFeedOnly = RoomProtection.statusForRoom(1L, emptyList(), listOf(feed(1, 1L)))
        assertFalse(inFeedOnly.outbound)
        assertTrue(inFeedOnly.inbound)
        assertEquals("go-mmt sync: receiving only. Sending is not set up yet.", inFeedOnly.summaryLine)
        assertEquals("Connect this room's calendar so your direct bookings are sent to go-mmt.", inFeedOnly.guidance)

        val inMirrorOnly = RoomProtection.statusForRoom(
            1L, emptyList(), emptyList(), listOf(mirror(1, "Mirror", 1L))
        )
        assertFalse(inMirrorOnly.outbound)
        assertTrue(inMirrorOnly.inbound)
        assertEquals("go-mmt sync: receiving only. Sending is not set up yet.", inMirrorOnly.summaryLine)
        assertEquals("Connect this room's calendar so your direct bookings are sent to go-mmt.", inMirrorOnly.guidance)

        val both = RoomProtection.statusForRoom(
            1L, listOf(room1), listOf(feed(1, 1L), feed(2, null))
        )
        assertTrue(both.outbound)
        assertTrue(both.inbound)
        assertEquals("go-mmt sync: sending and receiving.", both.summaryLine)
        assertNull("No guidance needed when both directions are wired", both.guidance)

        val bothWithMirror = RoomProtection.statusForRoom(
            1L, listOf(room1), listOf(feed(1, 1L)), listOf(mirror(1, "Mirror", null))
        )
        assertEquals("go-mmt sync: sending and receiving.", bothWithMirror.summaryLine)
        assertNull(bothWithMirror.guidance)
        assertTrue(bothWithMirror.bothRoutes)
    }
}
