package io.github.madebymaybe.homestaydiary.sync

import io.github.madebymaybe.homestaydiary.data.IcalFeedEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GoMmtWizardTest {

    private val room1 = CalendarSlot(CalendarSlot.roomKey(1L), CalendarSlotKind.ROOM, 1L, calendarId = 1001L)
    private val room2Disconnected = CalendarSlot(CalendarSlot.roomKey(2L), CalendarSlotKind.ROOM, 2L, calendarId = -1L)
    private val shared = CalendarSlot(CalendarSlot.SHARED_SLOT_KEY, CalendarSlotKind.SHARED, null, calendarId = 1000L)

    private fun feed(id: Long, unitId: Long?, enabled: Boolean = true) = IcalFeedEntity(
        id = id,
        label = "feed-$id",
        url = "https://example.com/$id.ics",
        unitId = unitId,
        enabled = enabled
    )

    @Test
    fun addFeedPrefillSuggestsGoMmtLabelForRoomAndWholeVillaForGeneric() {
        val roomPrefill = GoMmtWizard.addFeedPrefillForRoom("  Room 1  ", 7L)
        assertEquals("go-mmt - Room 1", roomPrefill.label)
        assertEquals(7L, roomPrefill.unitId)

        val generic = GoMmtWizard.addFeedPrefillForWholeVilla()
        assertEquals("", generic.label)
        assertEquals(null, generic.unitId)
    }

    @Test
    fun manualStepKeysArePerRoomAndStep() {
        assertEquals("room:1:calendarCopied", GoMmtWizard.key(1L, GoMmtWizard.STEP_CALENDAR_COPIED))
        assertEquals("room:1:pastedInGoMmt", GoMmtWizard.key(1L, GoMmtWizard.STEP_PASTED_IN_GOMMT))
        assertTrue(
            GoMmtWizard.isManualStepDone(1L, GoMmtWizard.STEP_CALENDAR_COPIED, setOf("room:1:calendarCopied"))
        )
        assertFalse(
            GoMmtWizard.isManualStepDone(2L, GoMmtWizard.STEP_CALENDAR_COPIED, setOf("room:1:calendarCopied"))
        )
        assertFalse(
            GoMmtWizard.isManualStepDone(1L, GoMmtWizard.STEP_PASTED_IN_GOMMT, setOf("room:1:calendarCopied"))
        )
    }

    @Test
    fun stateStartsNotDoneWithoutSlotsFeedsOrProgress() {
        val state = GoMmtWizard.stateFor(1L, emptyList(), emptyList(), emptySet())
        assertFalse(state.step1Done)
        assertFalse(state.step2Done)
        assertFalse(state.step3Done)
        assertFalse(state.step4Done)
        assertEquals(0, state.inboundLinkCount)
    }

    @Test
    fun stateCombinesPersistedFlagsWithLiveSlotAndFeedState() {
        val progress = setOf(
            GoMmtWizard.key(1L, GoMmtWizard.STEP_CALENDAR_COPIED),
            GoMmtWizard.key(1L, GoMmtWizard.STEP_PASTED_IN_GOMMT)
        )
        val feeds = listOf(
            feed(1, 1L),
            feed(2, null),
            feed(3, 1L, enabled = false),
            feed(4, 2L)
        )
        val state = GoMmtWizard.stateFor(1L, listOf(shared, room1), feeds, progress)
        assertTrue(state.calendarCopied)
        assertTrue(state.step1Done)
        assertTrue(state.calendarConnected)
        assertTrue(state.step2Done)
        assertTrue(state.pastedInGoMmt)
        assertTrue(state.step3Done)
        assertEquals(2, state.inboundLinkCount) // own enabled feed + Whole Villa enabled feed
        assertEquals(listOf("feed-1", "feed-2 (Whole Villa)"), state.inboundLabels)
        assertTrue(state.step4Done)
        assertTrue(state.inbound)
    }

    @Test
    fun inboundLabelsShowTheActualFeedLabelsAndMarkWholeVillaSources() {
        val feeds = listOf(
            IcalFeedEntity(id = 11, label = "go-mmt", url = "https://example.com/1.ics", unitId = 1L),
            IcalFeedEntity(id = 12, label = "Airbnb", url = "https://example.com/2.ics", unitId = null),
            IcalFeedEntity(id = 13, label = "Booking.com", url = "https://example.com/3.ics", unitId = 2L),
            IcalFeedEntity(id = 14, label = "Disabled", url = "https://example.com/4.ics", unitId = 1L, enabled = false)
        )
        val state = GoMmtWizard.stateFor(1L, listOf(room1), feeds, emptySet())
        assertEquals(listOf("go-mmt", "Airbnb (Whole Villa)"), state.inboundLabels)
        assertEquals(2, state.inboundLinkCount)
        assertEquals(2, state.inboundFeedCount)
        assertEquals(0, state.inboundMirrorCount)
        assertFalse("Feeds only is not both routes", state.bothRoutes)
        assertEquals(
            "Booking website links reaching this room (2): go-mmt, Airbnb (Whole Villa)",
            "Booking website links reaching this room (${state.inboundLinkCount}): ${state.inboundLabels.joinToString(", ")}"
        )
    }

    @Test
    fun mirrorRouteCountsAsInboundAndBothRoutesIsFlagged() {
        val mirrors = listOf(
            MirroredCalendar(1, "go-mmt calendar", 1L),
            MirroredCalendar(2, "Airbnb calendar", null),
            MirroredCalendar(3, "Room 2 calendar", 2L),
            MirroredCalendar(4, "   ", 1L)
        )
        // Mirrors only: inbound and step 4 done, bothRoutes false.
        val mirrorOnly = GoMmtWizard.stateFor(
            unitId = 1L,
            slots = listOf(room1),
            feeds = emptyList(),
            progress = emptySet(),
            mirroredCalendars = mirrors
        )
        assertTrue(mirrorOnly.inbound)
        assertTrue(mirrorOnly.step4Done)
        assertEquals(0, mirrorOnly.inboundFeedCount)
        assertEquals(3, mirrorOnly.inboundMirrorCount) // calendar 1, Whole Villa 2, blank-name calendar 4
        assertEquals(
            listOf(
                "go-mmt calendar (mirrored calendar)",
                "Airbnb calendar (mirrored calendar) (Whole Villa)",
                "Mirrored calendar (mirrored calendar)"
            ),
            mirrorOnly.inboundMirrorLabels
        )
        assertFalse(mirrorOnly.bothRoutes)

        // Feed + mirror: both routes active and flagged.
        val both = GoMmtWizard.stateFor(
            unitId = 1L,
            slots = listOf(room1),
            feeds = listOf(feed(1, 1L)),
            progress = emptySet(),
            mirroredCalendars = mirrors
        )
        assertTrue(both.bothRoutes)
        assertEquals(1, both.inboundFeedCount)
        assertEquals(3, both.inboundMirrorCount)
        assertEquals(4, both.inboundLinkCount)
        assertEquals(
            listOf(
                "feed-1",
                "go-mmt calendar (mirrored calendar)",
                "Airbnb calendar (mirrored calendar) (Whole Villa)",
                "Mirrored calendar (mirrored calendar)"
            ),
            both.inboundLabels
        )
    }

    @Test
    fun manualFlagsAreIndependentOfAutoStatusAndPerRoom() {
        // Room 2 has manual ticks but no connected slot and only a room-1 feed: steps 2 and 4 stay open.
        val progress = setOf(
            GoMmtWizard.key(2L, GoMmtWizard.STEP_CALENDAR_COPIED),
            GoMmtWizard.key(2L, GoMmtWizard.STEP_PASTED_IN_GOMMT)
        )
        val state = GoMmtWizard.stateFor(2L, listOf(room2Disconnected, room1), listOf(feed(1, 1L)), progress)
        assertTrue(state.step1Done)
        assertTrue(state.step3Done)
        assertFalse("Disconnected slot is not step 2 done", state.step2Done)
        assertFalse("Another room's feed is not inbound for room 2", state.step4Done)
        assertEquals(0, state.inboundLinkCount)

        // Room 1 is auto-done for steps 2 and 4 even without manual ticks.
        val auto = GoMmtWizard.stateFor(1L, listOf(room1), listOf(feed(1, null)), emptySet())
        assertFalse(auto.step1Done)
        assertTrue(auto.step2Done)
        assertFalse(auto.step3Done)
        assertTrue(auto.step4Done)
        assertTrue(auto.inbound)
    }
}
