package io.github.madebymaybe.homestaydiary.sync

import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.BookingEventEntity
import io.github.madebymaybe.homestaydiary.data.DeletedBookingEntity
import io.github.madebymaybe.homestaydiary.data.DeletedBookingEventEntity
import io.github.madebymaybe.homestaydiary.domain.BookingStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarSlotLogicTest {

    private val shared = CalendarSlot(CalendarSlot.SHARED_SLOT_KEY, CalendarSlotKind.SHARED, null, 1000L)
    private val room1 = CalendarSlot(CalendarSlot.roomKey(1L), CalendarSlotKind.ROOM, 1L, 1001L)
    private val room2 = CalendarSlot(CalendarSlot.roomKey(2L), CalendarSlotKind.ROOM, 2L, 1002L)
    private val room2Disconnected = CalendarSlot(CalendarSlot.roomKey(2L), CalendarSlotKind.ROOM, 2L, -1L)

    private fun booking(
        id: Long,
        unitId: Long? = 1L,
        status: BookingStatus = BookingStatus.CONFIRMED,
        dirty: Boolean = false,
        guest: String = "Ramesh"
    ) = BookingEntity(
        id = id,
        unitId = unitId,
        guestName = guest,
        checkInEpochDay = 100,
        checkOutEpochDay = 102,
        status = status,
        dirty = dirty
    )

    private fun link(booking: BookingEntity, slot: CalendarSlot, signature: String = BookingSync.signatureOf(booking)) =
        BookingEventEntity(booking.id, slot.slotKey, slot.calendarId, 500L + booking.id, "uid-${booking.id}", signature)

    private fun calendar(id: Long, name: String = "Cal $id") = CalendarInfo(
        id = id,
        accountName = "host@gmail.com",
        accountType = "com.google",
        displayName = name,
        ownerAccount = "host@gmail.com",
        accessLevel = 700,
        colorArgb = 0
    )

    // ------------------------------------------------------------ target selection

    @Test
    fun roomBookingTargetsSharedAndItsOwnRoomOnly() {
        val targets = CalendarSlotLogic.targetSlotKeysFor(booking(1, unitId = 1L), listOf(shared, room1, room2))
        assertEquals(setOf("shared", "room:1"), targets)
    }

    @Test
    fun wholeVillaBookingTargetsSharedAndEveryConnectedRoomSlot() {
        val targets = CalendarSlotLogic.targetSlotKeysFor(booking(2, unitId = null), listOf(shared, room1, room2))
        assertEquals(setOf("shared", "room:1", "room:2"), targets)

        val withDisconnectedRoom = CalendarSlotLogic.targetSlotKeysFor(booking(2, unitId = null), listOf(shared, room1, room2Disconnected))
        assertEquals("Disconnected slots are not targets", setOf("shared", "room:1"), withDisconnectedRoom)
    }

    @Test
    fun cancelledBookingTargetsNoSlot() {
        val cancelled = booking(3, unitId = 1L, status = BookingStatus.CANCELLED)
        assertTrue(CalendarSlotLogic.targetSlotKeysFor(cancelled, listOf(shared, room1, room2)).isEmpty())
        assertFalse(CalendarSlotLogic.isTargetForSlot(cancelled, shared))
        assertFalse(CalendarSlotLogic.isTargetForSlot(cancelled, room1))
        assertFalse(CalendarSlotLogic.isTargetForSlot(booking(4, unitId = 1L), room2))
        assertFalse(CalendarSlotLogic.isTargetForSlot(booking(4, unitId = 1L), room2Disconnected))
        assertTrue(CalendarSlotLogic.isTargetForSlot(booking(4, unitId = null), room2))
        assertTrue(CalendarSlotLogic.isTargetForSlot(booking(4, unitId = 2L), room2))
    }

    // ------------------------------------------------------------ pending detection

    @Test
    fun cleanBookingWithAllTargetCopiesIsNotPending() {
        val b = booking(1, unitId = 1L)
        val links = mapOf(1L to listOf(link(b, shared), link(b, room1)))
        assertTrue(CalendarSlotLogic.pendingBookingIds(listOf(b), links, listOf(shared, room1, room2)).isEmpty())
    }

    @Test
    fun missingTargetCopyOrStaleSignatureMakesBookingPending() {
        val b = booking(1, unitId = 1L)
        // Room 1 copy exists with the right signature, shared copy is missing (Room 2 is not a target).
        val onlyRoom1 = mapOf(1L to listOf(link(b, room1)))
        assertEquals(setOf(1L), CalendarSlotLogic.pendingBookingIds(listOf(b), onlyRoom1, listOf(shared, room1, room2)))

        // Shared copy exists but carries an old signature.
        val staleShared = mapOf(1L to listOf(link(b, shared, signature = "old"), link(b, room1)))
        assertEquals(setOf(1L), CalendarSlotLogic.pendingBookingIds(listOf(b), staleShared, listOf(shared, room1)))

        // No linked slots connected at all: no targets and not dirty -> nothing to do.
        assertTrue(CalendarSlotLogic.pendingBookingIds(listOf(b), emptyMap(), emptyList()).isEmpty())
    }

    @Test
    fun dirtyBookingIsPendingEvenWithoutCopiesOrWithNoConnectedSlots() {
        val dirty = booking(1, unitId = 1L, dirty = true)
        assertEquals(setOf(1L), CalendarSlotLogic.pendingBookingIds(listOf(dirty), emptyMap(), listOf(shared, room1)))
        assertEquals(setOf(1L), CalendarSlotLogic.pendingBookingIds(listOf(dirty), emptyMap(), emptyList()))
    }

    @Test
    fun staleCopyInANonTargetSlotMakesBookingPending() {
        // Booking moved to Room 2, but the old Room 1 copy/link is still present.
        val moved = booking(1, unitId = 2L)
        val links = mapOf(1L to listOf(link(moved, shared), link(moved, room1), link(moved, room2)))
        assertEquals(setOf(1L), CalendarSlotLogic.pendingBookingIds(listOf(moved), links, listOf(shared, room1, room2)))

        val movedClean = mapOf(1L to listOf(link(moved, shared), link(moved, room2)))
        assertTrue(CalendarSlotLogic.pendingBookingIds(listOf(moved), movedClean, listOf(shared, room1, room2)).isEmpty())
    }

    @Test
    fun cancelledBookingIsPendingOnlyWhileDirtyOrCopiesExist() {
        val cancelled = booking(1, unitId = 1L, status = BookingStatus.CANCELLED)
        assertTrue(CalendarSlotLogic.pendingBookingIds(listOf(cancelled), emptyMap(), listOf(shared, room1)).isEmpty())
        assertEquals(
            setOf(1L),
            CalendarSlotLogic.pendingBookingIds(listOf(cancelled), mapOf(1L to listOf(link(cancelled, shared))), listOf(shared))
        )
        val dirtyCancelled = cancelled.copy(dirty = true)
        assertEquals(setOf(1L), CalendarSlotLogic.pendingBookingIds(listOf(dirtyCancelled), emptyMap(), listOf(shared)))
    }

    // ------------------------------------------------------------ connect dialog helper

    @Test
    fun availableCalendarsExcludeCalendarsConnectedToOtherSlots() {
        val writable = listOf(calendar(1), calendar(2), calendar(3), calendar(4))
        val slots = listOf(shared.copy(calendarId = 2L), room1.copy(calendarId = 1L), room2.copy(calendarId = -1L))

        // Connecting Room 2 may pick 3 or 4, never the shared calendar 2 or Room 1's calendar 1.
        assertEquals(listOf(3L, 4L), CalendarSlotLogic.availableCalendarsForSlot(writable, slots, "room:2").map { it.id })
        // Changing Room 1 must not offer the shared calendar, but its own currently connected calendar stays selectable.
        assertEquals(listOf(1L, 3L, 4L), CalendarSlotLogic.availableCalendarsForSlot(writable, slots, "room:1").map { it.id })
    }

    @Test
    fun suggestedCalendarNamesAreSlotSpecificAndBounded() {
        assertEquals("Homestay Diary", CalendarSlotLogic.suggestedCalendarName(shared, "Room 1"))
        assertEquals("Homestay Diary \u2014 Room 1", CalendarSlotLogic.suggestedCalendarName(room1, "Room 1"))
        val longName = "A".repeat(80)
        val suggested = CalendarSlotLogic.suggestedCalendarName(room1, longName)
        assertTrue(suggested.startsWith("Homestay Diary \u2014 "))
        assertEquals(60, suggested.length)
        assertEquals("Homestay Diary \u2014 Room 1", CalendarSlotLogic.suggestedCalendarName(room1, "  Room 1  "))
    }

    // ------------------------------------------------------------ legacy link migration

    @Test
    fun legacyMigrationPlanCopiesSharedLinksAndTombstonesAndIsIdempotent() {
        val b1 = BookingEntity(
            id = 1, unitId = 1L, guestName = "Old Linked", checkInEpochDay = 100, checkOutEpochDay = 102,
            calendarEventId = 501L, calendarEventUid = "u501", lastSyncedSignature = "sig-1", dirty = false
        )
        val b2 = BookingEntity(id = 2, unitId = 1L, guestName = "No Link", checkInEpochDay = 100, checkOutEpochDay = 102)
        val b3 = BookingEntity(
            id = 3, unitId = 1L, guestName = "Only Uid", checkInEpochDay = 100, checkOutEpochDay = 102,
            calendarEventUid = "only-uid"
        )
        val marker10 = DeletedBookingEntity(10, 801L, "u801", deletedAt = 77L, calendarId = 1000L)
        val marker11 = DeletedBookingEntity(11, null, null, deletedAt = 78L, calendarId = null)
        val marker12 = DeletedBookingEntity(12, null, "u12", deletedAt = 79L, calendarId = 1000L)

        val plan = CalendarSlotLogic.planLegacyLinkMigration(1000L, listOf(b1, b2, b3), listOf(marker10, marker11, marker12))

        assertEquals(
            listOf(BookingEventEntity(1, "shared", 1000L, 501L, "u501", "sig-1")),
            plan.bookingLinks
        )
        assertEquals(
            listOf(
                DeletedBookingEventEntity(10, 1000L, 801L, "u801", 77L),
                // Markers without an event id (deleted while disconnected in v0.2) become an
                // "unknown event" row so their booking ids stay suppressed.
                DeletedBookingEventEntity(11, -1L, -1L, null, 78L),
                DeletedBookingEventEntity(12, -1L, -1L, null, 79L)
            ),
            plan.deletedEvents
        )
        assertEquals(listOf(1L, 3L), plan.bookingIdsToClear)
        assertEquals(listOf(10L, 12L), plan.markerIdsToClear)
        assertFalse(plan.isEmpty)

        // Second run on the already-migrated rows (legacy columns cleared, tombstone rows exist) is a no-op.
        val migratedBookings = listOf(
            b1.copy(calendarEventId = null, calendarEventUid = null, lastSyncedSignature = "sig-1"),
            b2,
            b3.copy(calendarEventUid = null)
        )
        val migratedMarkers = listOf(
            marker10.copy(calendarEventId = null, calendarEventUid = null, calendarId = null),
            marker11,
            marker12.copy(calendarEventUid = null, calendarId = null)
        )
        val secondPlan = CalendarSlotLogic.planLegacyLinkMigration(
            1000L, migratedBookings, migratedMarkers, existingDeletedEvents = plan.deletedEvents
        )
        assertTrue(secondPlan.isEmpty)
        assertTrue(CalendarSlotLogic.planLegacyLinkMigration(1000L, emptyList(), emptyList()).isEmpty)
        // Markers with an event id still need a shared calendar; markers without one do not.
        assertTrue(CalendarSlotLogic.planLegacyLinkMigration(null, listOf(b1), listOf(marker10)).isEmpty)
        assertTrue(CalendarSlotLogic.planLegacyLinkMigration(-1L, listOf(b1), listOf(marker10)).isEmpty)
        val withoutShared = CalendarSlotLogic.planLegacyLinkMigration(null, listOf(b1), listOf(marker11))
        assertEquals(listOf(DeletedBookingEventEntity(11, -1L, -1L, null, 78L)), withoutShared.deletedEvents)
        assertTrue(withoutShared.bookingLinks.isEmpty())
        assertTrue(withoutShared.bookingIdsToClear.isEmpty())
    }

    @Test
    fun legacyMigrationApplyIsIdempotentAndPreservesUnknownMarkers() = runBlocking {
        val store = InMemoryCalendarSyncStore()
        val b1 = BookingEntity(
            id = 1, unitId = 1L, guestName = "Old Linked", checkInEpochDay = 100, checkOutEpochDay = 102,
            calendarEventId = 501L, calendarEventUid = "u501", lastSyncedSignature = "sig-1", dirty = false
        )
        store.seedBooking(b1)
        store.seedTombstone(DeletedBookingEntity(10, 801L, "u801", deletedAt = 77L, calendarId = 1000L))
        // v0.2 marker from a booking deleted while disconnected: no event id at all.
        store.seedTombstone(DeletedBookingEntity(11, null, null, deletedAt = 78L, calendarId = null))

        val plan = CalendarSlotLogic.planLegacyLinkMigration(
            1000L, store.getAllBookings(), store.getTombstones(), store.getDeletedBookingEvents()
        )
        store.applyLegacyLinkMigration(plan)

        val link = store.bookingEvents.getValue(1L to "shared")
        assertEquals(1000L, link.calendarId)
        assertEquals(501L, link.eventId)
        assertEquals("sig-1", link.syncedSignature)
        assertNull(store.bookings.getValue(1).calendarEventId)
        assertNull(store.bookings.getValue(1).calendarEventUid)
        val row = store.deletedEvents.getValue(10L to 1000L)
        assertEquals(801L, row.eventId)
        assertNull(store.tombstones.getValue(10).calendarEventId)
        assertNull(store.tombstones.getValue(10).calendarId)
        // Unknown marker 11 is preserved with an "unknown event" row, not pruned.
        val unknown = store.deletedEvents.getValue(11L to -1L)
        assertEquals(-1L, unknown.eventId)
        assertNull(unknown.eventUid)
        assertEquals(78L, unknown.deletedAt)
        assertEquals(setOf(10L, 11L), store.tombstones.keys)

        // Running the migration again changes nothing.
        val secondPlan = CalendarSlotLogic.planLegacyLinkMigration(
            1000L, store.getAllBookings(), store.getTombstones(), store.getDeletedBookingEvents()
        )
        assertTrue(secondPlan.isEmpty)
        store.applyLegacyLinkMigration(secondPlan)
        assertEquals(1, store.bookingEvents.size)
        assertEquals(2, store.deletedEvents.size)
        assertEquals(setOf(10L, 11L), store.tombstones.keys)

        // A marker with no rows and no legacy columns is an orphan and is pruned.
        store.deletedEvents.remove(11L to -1L)
        assertEquals(1, store.pruneTombstoneMarkersWithoutEvents())
        assertEquals(setOf(10L), store.tombstones.keys)
    }

    // ------------------------------------------------------------ calendar conflicts

    @Test
    fun calendarConflictDetectsCalendarUsedByAnotherSlot() {
        val slots = listOf(shared.copy(calendarId = 2L), room1.copy(calendarId = 1L))
        val conflictWithShared = CalendarSlotLogic.findCalendarConflict(slots, room2.copy(calendarId = 2L))
        assertEquals("shared", conflictWithShared?.slotKey)
        val conflictWithRoom1 = CalendarSlotLogic.findCalendarConflict(slots, shared.copy(calendarId = 1L))
        assertEquals("room:1", conflictWithRoom1?.slotKey)
        // Reconnecting the same slot to its own calendar is not a conflict.
        assertNull(CalendarSlotLogic.findCalendarConflict(slots, room1.copy(calendarId = 1L, displayName = "Renamed")))
        assertNull(CalendarSlotLogic.findCalendarConflict(slots, room2.copy(calendarId = 9L)))
        assertNull(CalendarSlotLogic.findCalendarConflict(slots, room2.copy(calendarId = -1L)))
    }

    @Test
    fun savingSlotWithCalendarUsedByAnotherSlotIsRejectedWithoutReassigningIt() {
        val settings = FakeSyncSettings(
            listOf(shared.copy(calendarId = 1000L), room1.copy(calendarId = 1001L))
        )
        // Trying to give Room 2 the shared calendar must not steal it from the shared slot.
        settings.saveCalendarSlot(room2.copy(calendarId = 1000L))
        assertEquals(setOf("shared", "room:1"), settings.slots.map { it.slotKey }.toSet())
        assertEquals(1000L, settings.slots.first { it.slotKey == "shared" }.calendarId)
        assertEquals(1001L, settings.slots.first { it.slotKey == "room:1" }.calendarId)
        assertTrue(settings.slots.none { it.slotKey == "room:2" })

        // Re-saving a slot with its own calendar (for example after a rename) still works.
        settings.saveCalendarSlot(room1.copy(displayName = "Renamed"))
        assertEquals(1001L, settings.slots.first { it.slotKey == "room:1" }.calendarId)
        assertEquals("Renamed", settings.slots.first { it.slotKey == "room:1" }.displayName)

        // A free calendar can be connected.
        settings.saveCalendarSlot(room2.copy(calendarId = 1002L))
        assertEquals(1002L, settings.slots.first { it.slotKey == "room:2" }.calendarId)
    }

    // ------------------------------------------------------------ parked links

    @Test
    fun parkedLinksAreIgnoredForPendingAndDirtyDoesNotStick() {
        val b = booking(1, unitId = 1L) // clean Room 1 booking
        // Room 1's slot is not configured at all (disconnected): its link is parked and ignored.
        val parkedOnly = mapOf(1L to listOf(link(b, room1)))
        assertTrue(
            "With no configured slots at all, a parked link causes no pending work",
            CalendarSlotLogic.pendingBookingIds(listOf(b), parkedOnly, emptyList()).isEmpty()
        )
        val parkedAndShared = mapOf(1L to listOf(link(b, shared), link(b, room1)))
        assertTrue(
            "A clean booking whose configured copies are current and whose Room 1 link is parked is not pending",
            CalendarSlotLogic.pendingBookingIds(listOf(b), parkedAndShared, listOf(shared)).isEmpty()
        )
        // A dirty booking with parked links still pushes its configured targets once.
        val dirty = b.copy(dirty = true)
        assertEquals(
            setOf(1L),
            CalendarSlotLogic.pendingBookingIds(listOf(dirty), parkedAndShared, listOf(shared))
        )
        assertTrue(
            "Clean booking with current shared copy and a parked Room 1 link is not pending",
            CalendarSlotLogic.pendingBookingIds(listOf(b), parkedAndShared, listOf(shared)).isEmpty()
        )
    }

    @Test
    fun cancelledBookingWithOnlyParkedLinksIsNotPending() {
        val cancelled = booking(1, unitId = 1L, status = BookingStatus.CANCELLED)
        val parkedOnly = mapOf(1L to listOf(link(cancelled, room1)))
        assertTrue(CalendarSlotLogic.pendingBookingIds(listOf(cancelled), parkedOnly, listOf(shared)).isEmpty())
        // A link to a slot that still exists keeps the cancelled booking pending so the copy is removed.
        assertEquals(
            setOf(1L),
            CalendarSlotLogic.pendingBookingIds(listOf(cancelled), parkedOnly, listOf(shared, room1))
        )
    }

    @Test
    fun linkToExistingSlotRunningAnotherCalendarIsPendingButParkedGoneSlotIsNot() {
        val b = booking(1, unitId = 1L)
        // Room 1 slot exists but now points at calendar 2001; the link still points at old 1001.
        val replacedSlot = room1.copy(calendarId = 2001L)
        val oldLink = mapOf(1L to listOf(link(b, shared), link(b, room1)))
        assertEquals(
            setOf(1L),
            CalendarSlotLogic.pendingBookingIds(listOf(b), oldLink, listOf(shared, replacedSlot))
        )
        // When the slot is not configured at all the same link is parked and ignored.
        assertTrue(CalendarSlotLogic.pendingBookingIds(listOf(b), oldLink, listOf(shared)).isEmpty())
    }
}
