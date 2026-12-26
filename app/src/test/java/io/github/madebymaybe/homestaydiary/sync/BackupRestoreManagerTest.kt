package io.github.madebymaybe.homestaydiary.sync

import io.github.madebymaybe.homestaydiary.data.BackupData
import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.DeletedBookingEntity
import io.github.madebymaybe.homestaydiary.data.IcalFeedEntity
import io.github.madebymaybe.homestaydiary.data.UnitEntity
import io.github.madebymaybe.homestaydiary.domain.BookingSource
import io.github.madebymaybe.homestaydiary.domain.BookingStatus
import io.github.madebymaybe.homestaydiary.domain.RoomPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking
import java.time.LocalDate

class BackupRestoreManagerTest {
    private val calendarId = 10L
    private val connection = CalendarConnection(calendarId, "host@gmail.com", "com.google", "Homestay Diary", "host@gmail.com")
    private val now = 5_000L

    private fun day(year: Int, month: Int, date: Int): Long = LocalDate.of(year, month, date).toEpochDay()

    private fun unit(id: Long, name: String) = UnitEntity(id = id, name = name, colorArgb = RoomPalette.colorForIndex(id.toInt()), sortOrder = id.toInt())

    private fun booking(
        id: Long,
        guest: String = "Guest $id",
        status: BookingStatus = BookingStatus.CONFIRMED,
        eventId: Long? = null
    ) = BookingEntity(
        id = id,
        unitId = 1L,
        guestName = guest,
        checkInEpochDay = day(2026, 12, 1),
        checkOutEpochDay = day(2026, 12, 3),
        totalAmount = 5000,
        advanceAmount = 2000,
        source = BookingSource.CALL,
        status = status,
        calendarEventId = eventId,
        calendarEventUid = eventId?.let { "uid-$it" },
        dirty = false,
        updatedAt = 1
    )

    private fun seedGatewayEvent(gateway: FakeCalendarGateway, eventId: Long, booking: BookingEntity) {
        gateway.seedEvent(
            eventId = eventId,
            startEpochDay = booking.checkInEpochDay,
            endEpochDay = booking.checkOutEpochDay,
            title = BookingSync.titleFor(booking.guestName, booking.status, "Room 1"),
            description = BookingSync.encodeDescription(booking.copy(calendarEventId = eventId)),
            status = booking.status
        )
    }

    @Test
    fun restoreDeletesOldLinkedEventsAbsentFromBackupAndReconcilesTombstones() = runBlocking {
        val store = InMemoryRestoreStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(connection, property = "Old Name")

        val oldOne = booking(id = 1, guest = "Old One", eventId = 101)
        val kept = booking(id = 2, guest = "Kept Guest", eventId = 102)
        val oldUnlinked = booking(id = 3, guest = "Never Synced")
        val restoredFromOldTombstone = booking(id = 4, guest = "Restored Guest", eventId = 104)
        store.bookings[1] = oldOne
        store.bookings[2] = kept
        store.bookings[3] = oldUnlinked
        store.tombstones[4] = DeletedBookingEntity(4, 104, "uid-104", deletedAt = 1, calendarId = calendarId)
        store.tombstones[9] = DeletedBookingEntity(9, 909, "uid-909", deletedAt = 1, calendarId = 999L) // other calendar, must stay
        seedGatewayEvent(gateway, 101, oldOne)
        seedGatewayEvent(gateway, 102, kept)
        gateway.seedEvent(104, day(2026, 12, 10), day(2026, 12, 12), "Restored Guest \u00B7 Room 1", "x")

        val cancelledInBackup = booking(id = 6, guest = "Cancelled", status = BookingStatus.CANCELLED)
        val data = BackupData(
            propertyName = "Backup Homestay",
            units = listOf(unit(1, "Room 1"), unit(2, "Room 2")),
            bookings = listOf(kept, restoredFromOldTombstone, cancelledInBackup),
            feeds = listOf(IcalFeedEntity(id = 1, label = "go-mmt", url = "https://example.com/a.ics", unitId = 1, lastFetchedAt = 77, lastError = "old", emptyStreak = 2))
        )

        val report = BackupRestoreManager(store, gateway, settings, clock = { now }).restore(data)

        // Store content was swapped in one call.
        assertEquals(setOf(2L, 4L, 6L), store.bookings.keys)
        assertEquals("Backup Homestay", settings.property)
        assertEquals(setOf(1L, 2L), store.units.keys)
        val feed = store.feeds.getValue(1)
        assertNull(feed.lastFetchedAt)
        assertNull(feed.lastError)
        assertEquals(0, feed.emptyStreak)

        // Restored active bookings get no calendar link and are queued; cancelled ones are not.
        val restored2 = store.bookings.getValue(2)
        assertNull(restored2.calendarEventId)
        assertNull(restored2.calendarEventUid)
        assertNull(restored2.lastSyncedSignature)
        assertTrue(restored2.dirty)
        assertEquals(now, restored2.updatedAt)
        assertTrue(store.bookings.getValue(4).dirty)
        assertFalse(store.bookings.getValue(6).dirty)

        // Tombstone for restored id 4 was cleared; unrelated tombstone 9 stays; removed booking 1 was deleted now.
        assertNull(store.tombstones[4])
        assertNotNull(store.tombstones[9])
        assertNull(store.tombstones[1])

        // Only the event of the removed linked booking was deleted; event 102 is reused by adoption later.
        assertEquals(listOf(101L), gateway.deletedEventIds)
        assertFalse(gateway.events.containsKey(101L))
        assertTrue(gateway.events.containsKey(102L))
        assertEquals(1, report.removedBookings)
        assertEquals(1, report.removedEventsDeleted)
        assertEquals(0, report.removedEventsPending)
    }

    @Test
    fun restoreKeepsTombstoneWhenEventDeleteFailsAndNextSyncNeverReimportsIt() = runBlocking {
        val store = InMemoryRestoreStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(connection, property = "Old Name")
        val oldOne = booking(id = 1, guest = "Old One", eventId = 101)
        val kept = booking(id = 2, guest = "Kept Guest", eventId = 102)
        store.bookings[1] = oldOne
        seedGatewayEvent(gateway, 101, oldOne)
        seedGatewayEvent(gateway, 102, kept)
        gateway.deleteSucceeds = false

        val data = BackupData(
            propertyName = "Backup Homestay",
            units = listOf(unit(1, "Room 1")),
            bookings = listOf(kept),
            feeds = emptyList()
        )
        val report = BackupRestoreManager(store, gateway, settings, clock = { now }).restore(data)

        assertNull(store.bookings[1])
        val pendingTombstone = store.tombstones.getValue(1)
        assertEquals(101L, pendingTombstone.calendarEventId)
        assertEquals(calendarId, pendingTombstone.calendarId)
        assertEquals(1, report.removedEventsPending)
        assertEquals(0, report.removedEventsDeleted)
        assertTrue(gateway.events.containsKey(101L))

        // Simulate the sync that runs right after restore (share the same in-memory data by copying it over).
        val syncStore = InMemoryCalendarSyncStore()
        store.units.values.forEach { syncStore.seedUnit(it) }
        store.bookings.values.forEach { syncStore.seedBooking(it) }
        store.tombstones.values.forEach { syncStore.seedTombstone(it) }
        gateway.deleteSucceeds = true
        val sync = CalendarSyncManager(syncStore, gateway, settings, clock = { now + 1000 })
        val syncReport = sync.syncAll()

        // Old event 101 is deleted through the tombstone and never imported; event 102 was adopted, not duplicated.
        assertFalse(gateway.events.containsKey(101L))
        assertTrue(gateway.events.containsKey(102L))
        assertEquals(1, gateway.events.size)
        assertEquals(setOf(2L), syncStore.bookings.keys)
        assertTrue(syncStore.tombstones.isEmpty())
        assertEquals(0, syncReport.importedFromCalendar)
        assertEquals(1, syncReport.deletedTombstonedEvents)
        assertEquals(1, syncReport.pushed)
        val restored = syncStore.bookings.getValue(2)
        assertFalse(restored.dirty)
        assertEquals(102L, restored.calendarEventId)
    }

    @Test
    fun restoreWhileDisconnectedNeverTouchesCalendarAndKeepsTombstone() = runBlocking {
        val store = InMemoryRestoreStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(CalendarConnection(), property = "Old Name")
        val oldOne = booking(id = 1, guest = "Old One", eventId = 101)
        store.bookings[1] = oldOne
        seedGatewayEvent(gateway, 101, oldOne)

        val data = BackupData(
            propertyName = "Restored While Offline",
            units = listOf(unit(1, "Room 1")),
            bookings = emptyList(),
            feeds = emptyList()
        )
        val report = BackupRestoreManager(store, gateway, settings, clock = { now }).restore(data)

        assertTrue(store.bookings.isEmpty())
        assertTrue(store.units.isNotEmpty())
        val tombstone = store.tombstones.getValue(1)
        assertEquals(101L, tombstone.calendarEventId)
        assertNull(tombstone.calendarId) // no calendar was connected
        assertTrue(gateway.deletedEventIds.isEmpty())
        assertTrue(gateway.events.containsKey(101L))
        assertEquals(1, report.removedEventsPending)
        assertEquals("Restored While Offline", settings.property)
    }
}
