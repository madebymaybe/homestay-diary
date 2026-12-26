package io.github.madebymaybe.homestaydiary.sync

import io.github.madebymaybe.homestaydiary.data.BackupData
import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.BookingEventEntity
import io.github.madebymaybe.homestaydiary.data.DeletedBookingEntity
import io.github.madebymaybe.homestaydiary.data.DeletedBookingEventEntity
import io.github.madebymaybe.homestaydiary.data.IcalFeedEntity
import io.github.madebymaybe.homestaydiary.data.UnitEntity
import io.github.madebymaybe.homestaydiary.domain.BookingSource
import io.github.madebymaybe.homestaydiary.domain.BookingStatus
import io.github.madebymaybe.homestaydiary.domain.RoomPalette
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BackupRestoreManagerTest {
    private val now = 5_000L

    private val shared = CalendarSlot(
        CalendarSlot.SHARED_SLOT_KEY, CalendarSlotKind.SHARED, null, 1000L,
        "host@gmail.com", "com.google", "Homestay Diary", "host@gmail.com"
    )
    private val room1 = CalendarSlot(
        CalendarSlot.roomKey(1L), CalendarSlotKind.ROOM, 1L, 1001L,
        "host@gmail.com", "com.google", "Homestay Diary \u2014 Room 1", "host@gmail.com"
    )

    private fun day(year: Int, month: Int, date: Int): Long = LocalDate.of(year, month, date).toEpochDay()

    private fun unit(id: Long, name: String) = UnitEntity(
        id = id, name = name, colorArgb = RoomPalette.colorForIndex(id.toInt()), sortOrder = id.toInt()
    )

    private fun booking(
        id: Long,
        guest: String = "Guest $id",
        unitId: Long? = 1L,
        status: BookingStatus = BookingStatus.CONFIRMED
    ) = BookingEntity(
        id = id,
        unitId = unitId,
        guestName = guest,
        checkInEpochDay = day(2026, 12, 1),
        checkOutEpochDay = day(2026, 12, 3),
        totalAmount = 5000,
        advanceAmount = 2000,
        source = BookingSource.CALL,
        status = status,
        dirty = false,
        updatedAt = 1
    )

    private fun link(booking: BookingEntity, slot: CalendarSlot, eventId: Long) = BookingEventEntity(
        bookingId = booking.id,
        slotKey = slot.slotKey,
        calendarId = slot.calendarId,
        eventId = eventId,
        eventUid = "uid-$eventId",
        syncedSignature = BookingSync.signatureOf(booking)
    )

    private fun seedEvent(gateway: FakeCalendarGateway, slot: CalendarSlot, eventId: Long, booking: BookingEntity) {
        val snapshot = BookingSync.snapshotOf(booking)
        gateway.seedEvent(
            calendarId = slot.calendarId,
            eventId = eventId,
            startEpochDay = snapshot.checkInEpochDay,
            endEpochDay = snapshot.checkOutEpochDay,
            title = BookingSync.titleFor(snapshot.guestName, snapshot.status, "Room 1"),
            description = BookingSync.encodeDescription(booking),
            status = snapshot.status
        )
    }

    @Test
    fun restoreDeletesRemovedEventsPerSlotAndClearsTombstonesForRestoredIds() = runBlocking {
        val store = InMemoryRestoreStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(listOf(shared, room1), property = "Old Name")

        val removed = booking(id = 1, guest = "Removed Guest")
        val kept = booking(id = 2, guest = "Kept Guest")
        val unlinkedRemoved = booking(id = 3, guest = "Never Synced")
        val restoredFormerlyTombstoned = booking(id = 4, guest = "Restored Guest")
        store.units[1] = unit(1, "Room 1")
        store.units[2] = unit(2, "Room 2")
        store.bookings[1] = removed
        store.bookings[2] = kept
        store.bookings[3] = unlinkedRemoved
        store.bookingEvents[1L to "shared"] = link(removed, shared, 101)
        store.bookingEvents[1L to "room:1"] = link(removed, room1, 111)
        store.bookingEvents[2L to "shared"] = link(kept, shared, 102)
        store.bookingEvents[2L to "room:1"] = link(kept, room1, 112)
        // Restored booking 4 still has an old tombstone row + marker: both must be cleared.
        store.tombstones[4] = DeletedBookingEntity(4, null, null, deletedAt = 1)
        store.deletedEvents[4L to 1000L] = DeletedBookingEventEntity(4, 1000, 104, "uid-104", deletedAt = 1)
        // Unrelated tombstone for another calendar must stay.
        store.tombstones[9] = DeletedBookingEntity(9, null, null, deletedAt = 1)
        store.deletedEvents[9L to 999L] = DeletedBookingEventEntity(9, 999, 909, "uid-909", deletedAt = 1)
        seedEvent(gateway, shared, 101, removed)
        seedEvent(gateway, room1, 111, removed)
        seedEvent(gateway, shared, 102, kept)
        seedEvent(gateway, room1, 112, kept)
        seedEvent(gateway, shared, 104, restoredFormerlyTombstoned)

        val cancelledInBackup = booking(id = 6, guest = "Cancelled", status = BookingStatus.CANCELLED)
        val data = BackupData(
            propertyName = "Backup Homestay",
            units = listOf(unit(1, "Room 1"), unit(2, "Room 2")),
            bookings = listOf(
                kept.copy(calendarEventId = 102, calendarEventUid = "uid-102"),
                restoredFormerlyTombstoned.copy(calendarEventId = 104, calendarEventUid = "uid-104"),
                cancelledInBackup
            ),
            feeds = listOf(IcalFeedEntity(id = 1, label = "go-mmt", url = "https://example.com/a.ics", unitId = 1, lastFetchedAt = 77, lastError = "old", emptyStreak = 2))
        )

        val report = BackupRestoreManager(store, gateway, settings, clock = { now }).restore(data)

        // Data swapped.
        assertEquals(setOf(2L, 4L, 6L), store.bookings.keys)
        assertEquals("Backup Homestay", settings.property)
        assertFalse(store.bookingEvents.isNotEmpty())
        val feed = store.feeds.getValue(1)
        assertNull(feed.lastFetchedAt)
        assertNull(feed.lastError)
        assertEquals(0, feed.emptyStreak)

        // Restored active bookings: links cleared, legacy fields cleared, queued for every slot.
        val restored2 = store.bookings.getValue(2)
        assertNull(restored2.calendarEventId)
        assertNull(restored2.calendarEventUid)
        assertNull(restored2.lastSyncedSignature)
        assertTrue(restored2.dirty)
        assertEquals(now, restored2.updatedAt)
        assertTrue(store.bookings.getValue(4).dirty)
        assertFalse(store.bookings.getValue(6).dirty)

        // Tombstones for restored id 4 are gone; unrelated 9 stays.
        assertNull(store.tombstones[4])
        assertNull(store.deletedEvents[4L to 1000L])
        assertNotNull(store.tombstones[9])
        assertNotNull(store.deletedEvents[9L to 999L])

        // Events of the removed booking were deleted from both slots and its tombstones pruned.
        assertEquals(setOf(101L, 111L), gateway.deletedEventIds.toSet())
        assertFalse(gateway.eventsOf(1000).containsKey(101L))
        assertFalse(gateway.eventsOf(1001).containsKey(111L))
        assertTrue(gateway.eventsOf(1000).containsKey(102L))
        assertTrue(gateway.eventsOf(1001).containsKey(112L))
        assertTrue(store.tombstones[1] == null)
        assertNull(store.deletedEvents[1L to 1000L])
        assertNull(store.deletedEvents[1L to 1001L])
        assertEquals(1, report.removedBookings)
        assertEquals(2, report.removedEventsDeleted)
        assertEquals(0, report.removedEventsPending)
    }

    @Test
    fun restoreKeepsFailedTombstoneAndPostRestoreSyncDeletesRemovedEventAndAdoptsKeptOnes() = runBlocking {
        val store = InMemoryRestoreStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(listOf(shared, room1), property = "Old Name")
        val removed = booking(id = 1, guest = "Removed Guest")
        val kept = booking(id = 2, guest = "Kept Guest")
        store.units[1] = unit(1, "Room 1")
        store.bookings[1] = removed
        store.bookings[2] = kept
        store.bookingEvents[1L to "shared"] = link(removed, shared, 101)
        store.bookingEvents[1L to "room:1"] = link(removed, room1, 111)
        store.bookingEvents[2L to "shared"] = link(kept, shared, 102)
        store.bookingEvents[2L to "room:1"] = link(kept, room1, 112)
        seedEvent(gateway, shared, 101, removed)
        seedEvent(gateway, room1, 111, removed)
        seedEvent(gateway, shared, 102, kept)
        seedEvent(gateway, room1, 112, kept)
        gateway.failDeleteEventIds.add(101L) // shared deletion fails; Room 1 deletion succeeds

        val data = BackupData("Restored Homestay", listOf(unit(1, "Room 1")), listOf(kept), emptyList())
        val report = BackupRestoreManager(store, gateway, settings, clock = { now }).restore(data)

        assertEquals(setOf(2L), store.bookings.keys)
        assertEquals(1, report.removedEventsDeleted) // Room 1 copy 111
        assertEquals(1, report.removedEventsPending) // shared copy 101
        assertNotNull("Tombstone marker stays while one event is pending", store.tombstones[1])
        assertEquals(setOf(1L to 1000L), store.deletedEvents.keys)
        assertTrue(gateway.eventsOf(1000).containsKey(101L))
        assertFalse(gateway.eventsOf(1001).containsKey(111L))
        assertTrue(store.bookings.getValue(2).dirty)

        // Simulate the sync right after the restore with the same in-memory data.
        val syncStore = InMemoryCalendarSyncStore()
        store.units.values.forEach { syncStore.seedUnit(it) }
        store.bookings.values.forEach { syncStore.seedBooking(it) }
        store.tombstones.values.forEach { syncStore.seedTombstone(it) }
        store.deletedEvents.values.forEach { syncStore.seedDeletedEvent(it) }
        gateway.failDeleteEventIds.clear()
        val sync = CalendarSyncManager(syncStore, gateway, settings, clock = { now + 1000 })

        val syncReport = sync.syncAll()

        // Restored booking 2 was pushed to both slots by adopting events 102 and 112 (no duplicates).
        assertEquals(1, syncStore.bookings.size)
        assertEquals("Only kept event 102 remains; tombstoned 101 is deleted", setOf(102L), gateway.eventsOf(1000).keys)
        assertEquals(setOf(112L), gateway.eventsOf(1001).keys)
        assertEquals(setOf("shared", "room:1"), syncStore.linksOf(2).map { it.slotKey }.toSet())
        assertEquals(0, syncReport.importedFromCalendar)
        assertEquals(1, syncReport.deletedTombstonedEvents)
        assertEquals(2, syncReport.pushed)
        assertTrue("Tombstones are pruned once empty", syncStore.tombstones.isEmpty() && syncStore.deletedEvents.isEmpty())
        assertFalse(syncStore.bookings.getValue(2).dirty)
        assertEquals(now + 1000, settings.lastSync)
    }

    @Test
    fun restoreKeepsTombstoneForUnconnectedSlotWithoutTouchingItsCalendar() = runBlocking {
        val store = InMemoryRestoreStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(listOf(shared), property = "Old Name") // room1 slot is not connected
        val removed = booking(id = 1, guest = "Removed Guest")
        store.units[1] = unit(1, "Room 1")
        store.bookings[1] = removed
        store.bookingEvents[1L to "shared"] = link(removed, shared, 101)
        store.bookingEvents[1L to "room:1"] = link(removed, room1, 111)
        seedEvent(gateway, shared, 101, removed)
        seedEvent(gateway, room1, 111, removed)

        val data = BackupData("Restored While Room Offline", listOf(unit(1, "Room 1")), emptyList(), emptyList())
        val report = BackupRestoreManager(store, gateway, settings, clock = { now }).restore(data)

        assertTrue(store.bookings.isEmpty())
        assertEquals("Restored While Room Offline", settings.property)
        assertEquals(1, report.removedEventsDeleted) // shared copy
        assertEquals(1, report.removedEventsPending) // Room 1 copy
        assertEquals(setOf(1L to 1001L), store.deletedEvents.keys)
        assertNotNull(store.tombstones[1])
        assertTrue("Room 1 calendar must not be touched", gateway.eventsOf(1001).containsKey(111L))
        assertFalse(gateway.deletedEventIds.contains(111L))
        assertFalse(gateway.eventsOf(1000).containsKey(101L))
    }
}
