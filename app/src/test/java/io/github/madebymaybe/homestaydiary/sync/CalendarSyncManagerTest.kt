package io.github.madebymaybe.homestaydiary.sync

import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.DeletedBookingEntity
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

class CalendarSyncManagerTest {
    private val calendarId = 10L
    private val connection = CalendarConnection(
        calendarId = calendarId,
        accountName = "host@gmail.com",
        accountType = "com.google",
        displayName = "Homestay Diary",
        ownerAccount = "host@gmail.com"
    )
    private val now = 1_000_000L

    private fun day(year: Int, month: Int, date: Int): Long = LocalDate.of(year, month, date).toEpochDay()

    private fun baseStore(): InMemoryCalendarSyncStore = InMemoryCalendarSyncStore()
        .seedUnit(UnitEntity(id = 1, name = "Room 1", colorArgb = RoomPalette.colors[0], sortOrder = 0))
        .seedUnit(UnitEntity(id = 2, name = "Room 2", colorArgb = RoomPalette.colors[1], sortOrder = 1))

    private fun booking(
        id: Long,
        unitId: Long? = 1L,
        guest: String = "Ramesh",
        phone: String = "98765 43210",
        start: Long = day(2026, 12, 1),
        end: Long = day(2026, 12, 3),
        adults: Int = 2,
        children: Int = 0,
        total: Long = 5000,
        advance: Long = 2000,
        source: BookingSource = BookingSource.CALL,
        status: BookingStatus = BookingStatus.CONFIRMED,
        notes: String = "",
        eventId: Long? = null,
        dirty: Boolean = false,
        updatedAt: Long = 100,
        createdAt: Long = 1
    ): BookingEntity = BookingEntity(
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
        notes = notes,
        calendarEventId = eventId,
        calendarEventUid = eventId?.let { "uid-$it" },
        createdAt = createdAt,
        updatedAt = updatedAt,
        dirty = dirty
    )

    /** A clean, already linked booking whose lastSyncedSignature matches its fields. */
    private fun linkedBooking(
        id: Long,
        eventId: Long,
        unitId: Long? = 1L,
        guest: String = "Ramesh",
        phone: String = "98765 43210",
        start: Long = day(2026, 12, 1),
        end: Long = day(2026, 12, 3),
        adults: Int = 2,
        children: Int = 0,
        total: Long = 5000,
        advance: Long = 2000,
        source: BookingSource = BookingSource.CALL,
        status: BookingStatus = BookingStatus.CONFIRMED,
        notes: String = "",
        updatedAt: Long = 100
    ): BookingEntity {
        val base = booking(
            id = id, unitId = unitId, guest = guest, phone = phone, start = start, end = end,
            adults = adults, children = children, total = total, advance = advance, source = source,
            status = status, notes = notes, eventId = eventId, dirty = false, updatedAt = updatedAt
        )
        return base.copy(lastSyncedSignature = BookingSync.signatureOf(base))
    }

    private fun seedEventFor(gateway: FakeCalendarGateway, eventId: Long, booking: BookingEntity, unitName: String? = "Room 1") {
        val snapshot = BookingSync.snapshotOf(booking)
        gateway.seedEvent(
            eventId = eventId,
            startEpochDay = snapshot.checkInEpochDay,
            endEpochDay = snapshot.checkOutEpochDay,
            title = BookingSync.titleFor(snapshot.guestName, snapshot.status, unitName),
            description = BookingSync.encodeDescription(booking.copy(calendarEventId = eventId)),
            status = snapshot.status
        )
    }

    private fun manager(store: InMemoryCalendarSyncStore, gateway: FakeCalendarGateway, settings: FakeSyncSettings): CalendarSyncManager =
        CalendarSyncManager(store, gateway, settings, clock = { now })

    // ------------------------------------------------------------------ B1

    @Test
    fun tombstonedFooterIdDeletesEventAndNeverImports() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(connection)
        seedEventFor(gateway, 777, booking(id = 42, guest = "Deleted Guest", phone = "", eventId = 777), "Room 1")
        store.seedTombstone(DeletedBookingEntity(bookingId = 42, calendarEventId = null, calendarEventUid = null, deletedAt = 1, calendarId = calendarId))

        val report = manager(store, gateway, settings).syncAll()

        assertTrue(store.bookings.isEmpty())
        assertTrue(store.tombstones.isEmpty())
        assertEquals(listOf(777L), gateway.deletedEventIds)
        assertTrue(gateway.events.isEmpty())
        assertEquals(1, report.deletedTombstonedEvents)
        assertEquals(0, report.importedFromCalendar)
        assertTrue(report.message.contains("removed 1 deleted event"))
    }

    @Test
    fun tombstoneMatchedByCalendarEventIdDeletesEventWithoutFooterAndIsPruned() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(connection)
        // No footer at all: the physical event id is what links this event to the deleted booking.
        gateway.seedEvent(801, day(2026, 12, 5), day(2026, 12, 7), "Old event without footer", "Plain description")
        store.seedTombstone(DeletedBookingEntity(bookingId = 43, calendarEventId = 801, calendarEventUid = "u", deletedAt = 1, calendarId = calendarId))

        val report = manager(store, gateway, settings).syncAll()

        assertTrue(store.bookings.isEmpty())
        assertTrue(store.tombstones.isEmpty())
        assertEquals(listOf(801L), gateway.deletedEventIds)
        assertEquals(1, report.deletedTombstonedEvents)
    }

    @Test
    fun tombstoneStaysWhenDeleteFailsAndNoImportHappens() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(connection)
        seedEventFor(gateway, 777, booking(id = 42, guest = "Deleted Guest", eventId = 777), "Room 1")
        store.seedTombstone(DeletedBookingEntity(bookingId = 42, calendarEventId = 777, calendarEventUid = "uid-777", deletedAt = 1, calendarId = calendarId))
        gateway.deleteSucceeds = false

        val report = manager(store, gateway, settings).syncAll()

        assertTrue(store.bookings.isEmpty())
        assertNotNull(store.tombstones[42]) // kept for the next attempt
        assertTrue(gateway.events.containsKey(777L))
        assertEquals(0, report.deletedTombstonedEvents)
        assertFalse(report.message.contains("Everything is up to date"))
    }

    @Test
    fun deleteWhileConnectedRemovesRowAndEventAndPrunesTombstone() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(connection)
        val linked = linkedBooking(id = 1, eventId = 500)
        store.seedBooking(linked)
        seedEventFor(gateway, 500, linked)
        val sync = manager(store, gateway, settings)

        val deleted = sync.deleteBooking(linked)

        assertTrue(deleted)
        assertNull(store.bookings[1])
        assertTrue(store.tombstones.isEmpty())
        assertFalse(gateway.events.containsKey(500L))
        assertEquals(listOf(500L), gateway.deletedEventIds)
    }

    @Test
    fun deleteWhileDisconnectedThenReconnectDoesNotResurrect() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(connection)
        store.seedBooking(booking(id = 5, guest = "Ramesh", eventId = null, dirty = true, updatedAt = 200))
        val sync = manager(store, gateway, settings)

        // First sync pushes the booking and links it to event 500.
        val first = sync.syncAll()
        assertEquals(1, first.pushed)
        val linked = store.bookings.getValue(5)
        assertEquals(500L, linked.calendarEventId)
        assertFalse(linked.dirty)
        assertTrue(gateway.events.containsKey(500L))

        // Disconnect: event links are forgotten, the old event stays in the calendar.
        sync.resetForDisconnect()
        assertFalse(settings.connection.isConnected)
        assertNull(store.bookings.getValue(5).calendarEventId)
        assertTrue(gateway.events.containsKey(500L))

        // Delete while disconnected: the tombstone must survive (event id is unknown, calendar unknown).
        val live = store.getBooking(5)!!
        sync.deleteBooking(live)
        assertNull(store.bookings[5])
        val tombstone = store.tombstones.getValue(5)
        assertNull(tombstone.calendarEventId)
        assertNull(tombstone.calendarId)

        // Reconnect the SAME calendar: the old event (footer id 5) is deleted, never imported.
        sync.connectCalendar(connection)
        val report = sync.syncAll()

        assertTrue(store.bookings.isEmpty())
        assertTrue(store.tombstones.isEmpty())
        assertTrue(gateway.events.isEmpty())
        assertTrue(gateway.deletedEventIds.contains(500L))
        assertEquals(1, report.deletedTombstonedEvents)
        assertEquals(0, report.importedFromCalendar)
    }

    // ------------------------------------------------------------------ B2

    @Test
    fun zeroEventsWithLinkedBookingsCancelsNothingAndReportsWarning() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(connection)
        store.seedBooking(linkedBooking(id = 1, eventId = 500))
        // Calendar query succeeds but returns zero rows.

        val report = manager(store, gateway, settings).syncAll()

        assertNotNull(report.warning)
        assertTrue(report.message.contains("looks out of sync"))
        assertEquals(0, report.cancelledFromCalendarDeletion)
        assertEquals(BookingStatus.CONFIRMED, store.bookings.getValue(1).status)
        assertEquals(500L, store.bookings.getValue(1).calendarEventId)
        assertEquals(0L, settings.lastSync) // warning is not recorded as a successful sync
        assertTrue(gateway.deletedEventIds.isEmpty())
    }

    @Test
    fun massMissingEventsOverQuarterCancelsNothingAndReportsWarning() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(connection)
        for (i in 1..4) {
            val b = linkedBooking(id = i.toLong(), eventId = 500L + i)
            store.seedBooking(b)
            if (i <= 2) seedEventFor(gateway, 500L + i, b) // 2 of 4 missing = 50% > 25%
        }

        val report = manager(store, gateway, settings).syncAll()

        assertNotNull(report.warning)
        assertEquals(0, report.cancelledFromCalendarDeletion)
        (1L..4L).forEach { id ->
            assertEquals("Booking $id must stay confirmed", BookingStatus.CONFIRMED, store.bookings.getValue(id).status)
        }
        assertEquals(0L, settings.lastSync)
    }

    @Test
    fun singleMissingEventOutOfTwoIsStillCancelled() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(connection)
        val kept = linkedBooking(id = 1, eventId = 501)
        val gone = linkedBooking(id = 2, eventId = 502, guest = "Sita")
        store.seedBooking(kept).seedBooking(gone)
        seedEventFor(gateway, 501, kept) // event 502 no longer exists

        val report = manager(store, gateway, settings).syncAll()

        assertNull(report.warning)
        assertEquals(1, report.cancelledFromCalendarDeletion)
        assertEquals(BookingStatus.CONFIRMED, store.bookings.getValue(1).status)
        val cancelled = store.bookings.getValue(2)
        assertEquals(BookingStatus.CANCELLED, cancelled.status)
        assertNull(cancelled.calendarEventId)
        assertEquals(now, cancelled.updatedAt)
        assertEquals(now, settings.lastSync)
    }

    @Test
    fun singleLinkedBookingWithEmptyCalendarIsProtected() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(connection)
        store.seedBooking(linkedBooking(id = 1, eventId = 501))

        val report = manager(store, gateway, settings).syncAll()

        assertNotNull(report.warning)
        assertEquals(0, report.cancelledFromCalendarDeletion)
        assertEquals(BookingStatus.CONFIRMED, store.bookings.getValue(1).status)
        assertEquals(0L, settings.lastSync)
    }

    @Test
    fun unreadableCalendarIsNoOp() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(connection)
        store.seedBooking(linkedBooking(id = 1, eventId = 501))
        gateway.queryUnreadable = true

        val report = manager(store, gateway, settings).syncAll()

        assertTrue(report.connected)
        assertTrue(report.message.contains("Could not read"))
        assertEquals(0, report.cancelledFromCalendarDeletion)
        assertEquals(BookingStatus.CONFIRMED, store.bookings.getValue(1).status)
        assertEquals(0L, settings.lastSync)
    }

    // ------------------------------------------------------------------ H3

    @Test
    fun concurrentEditDuringPushIsRepushedAndNotLost() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(connection)
        store.seedBooking(booking(id = 7, guest = "Old Name", phone = "90000 00000", eventId = null, dirty = true, updatedAt = 100))
        var editedDuringFirstPush = false
        gateway.onUpsert = { _, booking ->
            if (!editedDuringFirstPush && booking.guestName == "Old Name") {
                editedDuringFirstPush = true
                // Simulate a newer revision being saved while the slow calendar write is in flight.
                store.bookings[7] = store.bookings.getValue(7).copy(
                    guestName = "New Name",
                    phone = "91111 22222",
                    totalAmount = 7000,
                    updatedAt = 200,
                    dirty = true
                )
            }
        }

        val report = manager(store, gateway, settings).syncAll()

        assertTrue(editedDuringFirstPush)
        assertEquals(1, gateway.events.size) // still one event, updated in place after adoption
        assertEquals(2, gateway.upsertedBookings.size) // old revision, then CAS miss, then new revision
        assertEquals("New Name", gateway.upsertedBookings.last().guestName)
        val finalBooking = store.bookings.getValue(7)
        assertEquals("New Name", finalBooking.guestName)
        assertEquals("91111 22222", finalBooking.phone)
        assertEquals(7000L, finalBooking.totalAmount)
        assertFalse(finalBooking.dirty)
        assertEquals(200L, finalBooking.updatedAt)
        assertEquals(500L, finalBooking.calendarEventId)
        val expectedSignature = BookingSync.signatureOf(
            finalBooking.copy(lastSyncedSignature = null)
        )
        assertEquals(expectedSignature, finalBooking.lastSyncedSignature)
        assertNull(report.warning)
        assertEquals(0, report.failedPushes)
        val event = gateway.events.values.single()
        assertTrue(event.title.startsWith("New Name"))
        assertTrue(event.description.contains("Total: Rs 7000"))
        assertTrue(event.description.contains("hd:v1;id=7;"))
    }

    // ------------------------------------------------------------------ H4

    @Test
    fun invalidCalendarIdentityRefusesToPushPullOrCancel() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(connection)
        // Calendar has no events at all, which would normally look like every booking was deleted.
        store.seedBooking(linkedBooking(id = 1, eventId = 501))
        store.seedBooking(booking(id = 2, guest = "Pending", dirty = true, eventId = null, updatedAt = 300))
        gateway.validation = CalendarValidation(false, "The connected calendar has changed. Please reconnect it in Settings.")

        val sync = manager(store, gateway, settings)
        val report = sync.syncAll()

        assertTrue(report.needsReconnect)
        assertFalse(report.connected)
        assertTrue(report.message.contains("reconnect", ignoreCase = true))
        assertEquals(0, gateway.queryCalls)
        assertEquals(0, gateway.upsertedBookings.size)
        assertEquals(BookingStatus.CONFIRMED, store.bookings.getValue(1).status)
        assertTrue(store.bookings.getValue(2).dirty)
        assertEquals(0L, settings.lastSync)
        assertFalse(sync.pushBooking(2))
        assertFalse(sync.checkConnection() == null)
    }

    // ------------------------------------------------------------------ L1 duplicates

    @Test
    fun duplicateFooterIdEventsKeepLinkedEventAndDeleteExtras() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(connection)
        val linked = linkedBooking(id = 5, eventId = 402, guest = "Ramesh")
        store.seedBooking(linked)
        // Event 401 is an older duplicate with the same footer id; event 402 is the one linked to the booking.
        seedEventFor(gateway, 401, linked)
        seedEventFor(gateway, 402, linked)

        val report = manager(store, gateway, settings).syncAll()

        assertEquals(listOf(401L), gateway.deletedEventIds)
        assertEquals(setOf(402L), gateway.events.keys)
        assertEquals(1, store.bookings.size)
        assertEquals(402L, store.bookings.getValue(5).calendarEventId)
        assertEquals(1, report.deletedDuplicateEvents)
        assertEquals(0, report.cancelledFromCalendarDeletion)
        assertEquals(BookingStatus.CONFIRMED, store.bookings.getValue(5).status)
    }

    @Test
    fun duplicateUnknownFooterIdEventsImportOnlyOnce() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(connection)
        val phantom = booking(id = 99, guest = "Airbnb Guest", source = BookingSource.CALL)
        seedEventFor(gateway, 601, phantom)
        seedEventFor(gateway, 602, phantom)

        val report = manager(store, gateway, settings).syncAll()

        assertEquals(1, report.importedFromCalendar)
        assertEquals(1, store.bookings.size)
        assertEquals(listOf(602L), gateway.deletedEventIds)
        assertEquals(setOf(601L), gateway.events.keys)
        val imported = store.bookings.values.single()
        assertEquals(601L, imported.calendarEventId)
        assertEquals(BookingSource.OTHER, imported.source)
    }

    // ------------------------------------------------------------------ L2

    @Test
    fun externalEditKeepsPhoneAndNotesWhenHumanLinesAreMissingAndKeepsSeparatorsInGuestName() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(connection)
        val existing = linkedBooking(
            id = 3, eventId = 300, guest = "Ramesh", phone = "98765 43210", notes = "Late arrival",
            start = day(2026, 12, 1), end = day(2026, 12, 3), updatedAt = 50
        )
        store.seedBooking(existing)
        // Externally edited event: guest name now contains " Â· ", dates/status/totals changed, and the
        // human "Phone:" / "Notes:" lines were removed. The unit suffix is still "Room 2".
        val editedFooter = "hd:v1;id=3;in=2026-12-02;out=2026-12-04;status=TENTATIVE;total=6000;advance=2500;adults=3;children=0;source=WHATSAPP"
        gateway.seedEvent(
            eventId = 300,
            startEpochDay = day(2026, 12, 2),
            endEpochDay = day(2026, 12, 4),
            title = "Ramesh \u00B7 Family \u00B7 Room 2",
            description = "Edited elsewhere, no phone or notes lines.\n\n--- homestay diary ---\n$editedFooter",
            status = BookingStatus.TENTATIVE
        )

        val report = manager(store, gateway, settings).syncAll()

        assertEquals(1, report.updatedFromCalendar)
        val updated = store.bookings.getValue(3)
        assertEquals("Ramesh \u00B7 Family", updated.guestName)
        assertEquals("98765 43210", updated.phone) // kept, not blanked
        assertEquals("Late arrival", updated.notes) // kept, not blanked
        assertEquals(1L, updated.unitId) // footer-matched events stay in their room
        assertEquals(day(2026, 12, 2), updated.checkInEpochDay)
        assertEquals(day(2026, 12, 4), updated.checkOutEpochDay)
        assertEquals(BookingStatus.TENTATIVE, updated.status)
        assertEquals(6000L, updated.totalAmount)
        assertEquals(2500L, updated.advanceAmount)
        assertEquals(3, updated.adults)
        assertEquals(0, updated.children)
        assertEquals(BookingSource.WHATSAPP, updated.source)
        assertEquals(now, updated.updatedAt)
        assertFalse(updated.dirty)
        assertEquals(BookingSync.signatureOf(updated), updated.lastSyncedSignature)
    }

    @Test
    fun externalEditWithBlankNotesLineClearsNotes() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(connection)
        val existing = linkedBooking(id = 3, eventId = 300, notes = "Late arrival")
        store.seedBooking(existing)
        gateway.seedEvent(
            eventId = 300,
            startEpochDay = existing.checkInEpochDay,
            endEpochDay = existing.checkOutEpochDay,
            title = "Ramesh \u00B7 Room 1",
            description = "Phone: 98765 43210\nNotes: \n\n--- homestay diary ---\n" + BookingSync.encodeDescription(existing).substringAfter("hd:v1")
                .let { "hd:v1$it" },
            status = BookingStatus.CONFIRMED
        )

        val report = manager(store, gateway, settings).syncAll()

        assertEquals(1, report.updatedFromCalendar)
        val updated = store.bookings.getValue(3)
        assertEquals("", updated.notes) // an explicit blank Notes line does clear it
        assertEquals("98765 43210", updated.phone)
    }

    @Test
    fun newExternalEventWithUnknownRoomBecomesWholeVillaWithNote() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(connection)
        gateway.seedEvent(
            eventId = 700,
            startEpochDay = day(2026, 12, 10),
            endEpochDay = day(2026, 12, 12),
            title = "Walk In \u00B7 Suite 9",
            description = "Phone: 9000000000",
            status = BookingStatus.CONFIRMED
        )

        val report = manager(store, gateway, settings).syncAll()

        assertEquals(1, report.importedFromCalendar)
        val imported = store.bookings.values.single()
        assertNull(imported.unitId)
        assertEquals("Walk In", imported.guestName)
        assertTrue(imported.notes.contains("Suite 9"))
        assertEquals(BookingSource.OTHER, imported.source)
        assertEquals(700L, imported.calendarEventId)
        assertFalse(imported.dirty)
    }

    @Test
    fun tombstoneForAnotherCalendarIsNotPrunedByThisCalendar() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(connection)
        // Same event id happens to be absent here, but the tombstone belongs to a different calendar.
        store.seedTombstone(DeletedBookingEntity(bookingId = 90, calendarEventId = 12345, calendarEventUid = "u", deletedAt = 1, calendarId = 999L))

        val report = manager(store, gateway, settings).syncAll()

        assertNotNull(store.tombstones[90])
        assertEquals(0, report.prunedTombstones)
        assertNull(report.warning)
        assertEquals(now, settings.lastSync) // normal sync succeeded and recorded its timestamp
    }

    // ------------------------------------------------------------------ N1 override

    @Test
    fun acceptDeletionsOverrideCancelsMissingBookingsAfterExplicitConfirmation() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(connection)
        store.seedBooking(linkedBooking(id = 1, eventId = 501))
        // Calendar is empty: the regular sync must protect the linked booking.
        val sync = manager(store, gateway, settings)

        val first = sync.syncAll()

        assertNotNull(first.warning)
        assertEquals(1, first.missingLinkedEvents)
        assertEquals(BookingStatus.CONFIRMED, store.bookings.getValue(1).status)
        val pendingWarning = sync.outOfSync.value
        assertNotNull(pendingWarning)
        assertEquals(1, pendingWarning!!.missingCount)
        assertTrue(pendingWarning.message.contains("looks out of sync"))

        // Explicit user override (after the confirmation dialog) ignores the guard and cancels the missing booking.
        val second = sync.syncAll(ignoreMissingGuard = true)

        assertNull(second.warning)
        assertEquals(0, second.missingLinkedEvents)
        assertEquals(1, second.cancelledFromCalendarDeletion)
        assertNull(sync.outOfSync.value)
        val cancelled = store.bookings.getValue(1)
        assertEquals(BookingStatus.CANCELLED, cancelled.status)
        assertNull(cancelled.calendarEventId)
        assertEquals(now, settings.lastSync)
    }

    // ------------------------------------------------------------------ N4 tombstone age prune

    @Test
    fun prunesExpiredTombstonesOnlyForOtherOrUnknownCalendars() = runBlocking {
        val dayMs = 24L * 60 * 60 * 1000
        val laterNow = 40L * dayMs
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(connection)
        // Old + same calendar: kept, the event may still exist there and is not confirmed deleted.
        store.seedTombstone(DeletedBookingEntity(71, 701, "u", deletedAt = laterNow - 40 * dayMs, calendarId = calendarId))
        // Old + other calendar: pruned.
        store.seedTombstone(DeletedBookingEntity(72, 702, "u", deletedAt = laterNow - 40 * dayMs, calendarId = 999L))
        // Old + unknown calendar (deleted while disconnected): pruned.
        store.seedTombstone(DeletedBookingEntity(73, null, null, deletedAt = laterNow - 40 * dayMs, calendarId = null))
        // Recent tombstones for other/unknown calendars: kept.
        store.seedTombstone(DeletedBookingEntity(74, 704, "u", deletedAt = laterNow - 5 * dayMs, calendarId = 999L))
        store.seedTombstone(DeletedBookingEntity(75, null, null, deletedAt = laterNow - 5 * dayMs, calendarId = null))
        // The old current-calendar tombstone still has its event in the calendar; deletion fails in this pass.
        gateway.seedEvent(701, day(2026, 12, 1), day(2026, 12, 3), "Old deleted guest", "hd:v1;id=71")
        gateway.deleteSucceeds = false

        val report = CalendarSyncManager(store, gateway, settings, clock = { laterNow }).syncAll()

        // 71 is kept because the connected calendar still contains its event and deletion is unconfirmed;
        // 72 and 73 are forgotten by the age rule; recent tombstones 74 and 75 stay.
        assertEquals(setOf(71L, 74L, 75L), store.tombstones.keys)
        assertEquals(2, report.prunedExpiredTombstones)
        assertEquals(1, report.tombstoneDeleteFailures)
        assertEquals(0, report.deletedTombstonedEvents)
        assertNull(report.warning)
        assertEquals(laterNow, settings.lastSync)

        // With no calendar connected, even the old tombstone for the last calendar is eventually forgotten.
        settings.clearCalendarConnection()
        val laterAgain = laterNow + dayMs
        val disconnectedReport = CalendarSyncManager(store, gateway, settings, clock = { laterAgain }).syncAll()

        assertFalse(settings.connection.isConnected)
        assertEquals(setOf(74L, 75L), store.tombstones.keys)
        assertEquals(1, disconnectedReport.prunedExpiredTombstones)
        // Only the first (connected) sync queried events; pruning runs before the not-connected early return.
        assertEquals(1, gateway.queryCalls)
    }
}
