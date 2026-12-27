package io.github.madebymaybe.homestaydiary.sync

import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.BookingEventEntity
import io.github.madebymaybe.homestaydiary.data.DeletedBookingEntity
import io.github.madebymaybe.homestaydiary.data.DeletedBookingEventEntity
import io.github.madebymaybe.homestaydiary.data.UnitEntity
import io.github.madebymaybe.homestaydiary.domain.BookingSource
import io.github.madebymaybe.homestaydiary.domain.BookingStatus
import io.github.madebymaybe.homestaydiary.domain.ConflictChecker
import io.github.madebymaybe.homestaydiary.domain.RoomPalette
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CalendarSyncManagerTest {
    private val now = 1_000_000L

    private val shared = CalendarSlot(
        slotKey = CalendarSlot.SHARED_SLOT_KEY,
        kind = CalendarSlotKind.SHARED,
        unitId = null,
        calendarId = 1000L,
        accountName = "host@gmail.com",
        accountType = "com.google",
        displayName = "Homestay Diary",
        ownerAccount = "host@gmail.com"
    )
    private val room1 = slotForRoom(1L, 1001L, "Room 1")
    private val room2 = slotForRoom(2L, 1002L, "Room 2")

    private fun slotForRoom(unitId: Long, calendarId: Long, roomName: String) = CalendarSlot(
        slotKey = CalendarSlot.roomKey(unitId),
        kind = CalendarSlotKind.ROOM,
        unitId = unitId,
        calendarId = calendarId,
        accountName = "host@gmail.com",
        accountType = "com.google",
        displayName = "Homestay Diary \u2014 $roomName",
        ownerAccount = "host@gmail.com"
    )

    private fun day(year: Int, month: Int, date: Int): Long = LocalDate.of(year, month, date).toEpochDay()

    private fun baseStore(): InMemoryCalendarSyncStore = InMemoryCalendarSyncStore()
        .seedUnit(UnitEntity(id = 1, name = "Room 1", colorArgb = RoomPalette.colors[0], sortOrder = 0))
        .seedUnit(UnitEntity(id = 2, name = "Room 2", colorArgb = RoomPalette.colors[1], sortOrder = 1))

    private fun settings(vararg slots: CalendarSlot): FakeSyncSettings = FakeSyncSettings(slots.toList())

    private fun manager(
        store: InMemoryCalendarSyncStore,
        gateway: FakeCalendarGateway,
        settings: FakeSyncSettings,
        clock: Long = now
    ): CalendarSyncManager = CalendarSyncManager(store, gateway, settings, clock = { clock })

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
        dirty: Boolean = true,
        updatedAt: Long = 100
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
        createdAt = 1,
        updatedAt = updatedAt,
        dirty = dirty
    )

    private fun sig(booking: BookingEntity): String = BookingSync.signatureOf(booking)

    /** Seeds an event in [slot]'s calendar for [booking] and the matching booking_events link. */
    private fun seedLinked(
        store: InMemoryCalendarSyncStore,
        gateway: FakeCalendarGateway,
        booking: BookingEntity,
        slot: CalendarSlot,
        eventId: Long,
        unitName: String?
    ) {
        val snapshot = BookingSync.snapshotOf(booking)
        gateway.seedEvent(
            calendarId = slot.calendarId,
            eventId = eventId,
            startEpochDay = snapshot.checkInEpochDay,
            endEpochDay = snapshot.checkOutEpochDay,
            title = BookingSync.titleFor(snapshot.guestName, snapshot.status, unitName),
            description = BookingSync.encodeDescription(booking),
            status = snapshot.status
        )
        store.seedBookingEvent(
            BookingEventEntity(
                bookingId = booking.id,
                slotKey = slot.slotKey,
                calendarId = slot.calendarId,
                eventId = eventId,
                eventUid = "uid-$eventId",
                syncedSignature = sig(booking)
            )
        )
    }

    private fun eventIdWithFooter(gateway: FakeCalendarGateway, calendarId: Long, bookingId: Long): Long? =
        gateway.eventsOf(calendarId).values.firstOrNull {
            BookingSync.parseDescription(it.description).bookingId == bookingId
        }?.eventId

    // ------------------------------------------------------- 1. room booking targets

    @Test
    fun roomBookingPushesOnlyToItsRoomSlotAndSharedSlot() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1, room2)
        store.seedBooking(booking(id = 1, unitId = 1L, dirty = true, updatedAt = 100))
        val sync = manager(store, gateway, settings)

        val report = sync.syncAll()

        assertEquals(setOf(1000L, 1001L), gateway.upsertCalls.map { it.calendarId }.toSet())
        assertTrue("Room 2 calendar must stay untouched", gateway.eventsOf(1002).isEmpty())
        assertEquals(1, gateway.eventsOf(1000).size)
        assertEquals(1, gateway.eventsOf(1001).size)
        val sharedEvent = gateway.eventsOf(1000).values.single()
        assertEquals("Ramesh \u00B7 Room 1", sharedEvent.title)
        assertEquals("Ramesh \u00B7 Room 1", gateway.eventsOf(1001).values.single().title)
        assertTrue(sharedEvent.description.contains("hd:v1;id=1;"))

        val links = store.linksOf(1).associateBy { it.slotKey }
        assertEquals(setOf("shared", "room:1"), links.keys)
        assertEquals(1000L, links.getValue("shared").calendarId)
        assertEquals(1001L, links.getValue("room:1").calendarId)
        val updated = store.bookings.getValue(1)
        assertEquals(sig(updated), links.getValue("shared").syncedSignature)
        assertEquals(sig(updated), links.getValue("room:1").syncedSignature)
        assertFalse(updated.dirty)
        assertEquals(sig(updated), updated.lastSyncedSignature)
        assertEquals(2, report.pushed)
        assertNull(report.warning)
        assertFalse(report.needsReconnect)
        assertEquals(now, settings.lastSync)

        val upsertsAfterFirst = gateway.upsertCalls.size
        val second = sync.syncAll()
        assertEquals("A second sync must not rewrite current copies", upsertsAfterFirst, gateway.upsertCalls.size)
        assertEquals(0, second.pushed)
        assertTrue(second.message.contains("Everything is up to date"))
    }

    // ------------------------------------------------------- 2. whole-villa targets

    @Test
    fun wholeVillaBookingPushesToSharedAndEveryConnectedRoomSlot() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1, room2)
        store.seedBooking(booking(id = 2, unitId = null, guest = "Patel Family", dirty = true, updatedAt = 100))
        val sync = manager(store, gateway, settings)

        val report = sync.syncAll()

        assertEquals(setOf(1000L, 1001L, 1002L), gateway.upsertCalls.map { it.calendarId }.toSet())
        assertEquals(3, gateway.upsertCalls.size)
        for (calendarId in listOf(1000L, 1001L, 1002L)) {
            val event = gateway.eventsOf(calendarId).values.single()
            assertEquals("Patel Family \u00B7 Whole Villa", event.title)
            assertTrue(event.description.contains("hd:v1;id=2;"))
        }
        assertEquals(setOf("shared", "room:1", "room:2"), store.linksOf(2).map { it.slotKey }.toSet())
        assertFalse(store.bookings.getValue(2).dirty)
        assertEquals(3, report.pushed)
        assertEquals(now, settings.lastSync)
    }

    // ------------------------------------------------------- 3. pending detection

    @Test
    fun pendingDetectionWritesOnlyTheMissingCopy() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1, room2)
        // Clean booking already synced to Room 1, but the shared copy is missing.
        val existing = booking(id = 1, unitId = 1L, guest = "Ramesh", dirty = false, updatedAt = 100)
        store.seedBooking(existing)
        seedLinked(store, gateway, existing, room1, eventId = 701L, unitName = "Room 1")
        val room1EventBefore = gateway.eventsOf(1001).getValue(701L)
        val room1LinkBefore = store.bookingEvents.getValue(1L to "room:1")
        assertEquals(setOf(1L), CalendarSlotLogic.pendingBookingIds(store.bookings.values, mapOf(1L to store.linksOf(1)), settings.slots))

        val report = manager(store, gateway, settings).syncAll()

        assertEquals(listOf(1000L), gateway.upsertCalls.map { it.calendarId })
        assertEquals(1, report.pushed)
        assertTrue("Room 1 copy must not be rewritten", gateway.upsertCalls.none { it.calendarId == 1001L })
        assertEquals(room1EventBefore, gateway.eventsOf(1001).getValue(701L))
        assertEquals(room1LinkBefore, store.bookingEvents.getValue(1L to "room:1"))
        assertEquals(1, gateway.eventsOf(1000).size)
        assertEquals(setOf("shared", "room:1"), store.linksOf(1).map { it.slotKey }.toSet())
        assertFalse(store.bookings.getValue(1).dirty)
        assertNull(report.warning)
    }

    // ------------------------------------------------------- 4. move room

    @Test
    fun movingBookingToAnotherRoomDeletesOldRoomEventAndPushesNewCopies() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1, room2)
        store.seedBooking(booking(id = 1, unitId = 1L, dirty = true, updatedAt = 100))
        val sync = manager(store, gateway, settings)
        sync.syncAll()
        val sharedEventId = gateway.eventsOf(1000).keys.single()
        val oldRoom1EventId = gateway.eventsOf(1001).keys.single()
        gateway.upsertCalls.clear()
        gateway.deletedEventIds.clear()

        // Same edit the repository performs when the user changes the room.
        store.bookings[1] = store.bookings.getValue(1).copy(unitId = 2L, dirty = true, updatedAt = 200)
        val pushed = sync.pushBooking(1)

        assertTrue(pushed)
        assertTrue("Old Room 1 event must be deleted", gateway.eventsOf(1001).isEmpty())
        assertTrue(gateway.deletedEventIds.contains(oldRoom1EventId))
        val calendarWrites = gateway.upsertCalls.map { it.calendarId }.toSet()
        assertEquals(setOf(1000L, 1002L), calendarWrites)
        assertEquals("Shared event is updated in place", sharedEventId, gateway.eventsOf(1000).keys.single())
        assertEquals(1, gateway.eventsOf(1002).size)
        val movedEvent = gateway.eventsOf(1002).values.single()
        assertEquals("Ramesh \u00B7 Room 2", movedEvent.title)
        assertEquals(setOf("shared", "room:2"), store.linksOf(1).map { it.slotKey }.toSet())
        assertNull(store.bookingEvents[1L to "room:1"])
        val updated = store.bookings.getValue(1)
        assertFalse(updated.dirty)
        assertEquals(2L, updated.unitId)
        assertEquals(sig(updated), store.bookingEvents.getValue(1L to "room:2").syncedSignature)
        assertEquals(sig(updated), store.bookingEvents.getValue(1L to "shared").syncedSignature)
    }

    // ------------------------------------------------------- 5. cancel

    @Test
    fun cancellingBookingDeletesEventsFromAllSlotsAndRemovesLinks() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1, room2)
        store.seedBooking(booking(id = 5, unitId = 1L, dirty = true, updatedAt = 100))
        val sync = manager(store, gateway, settings)
        sync.syncAll()
        val sharedEventId = gateway.eventsOf(1000).keys.single()
        val room1EventId = gateway.eventsOf(1001).keys.single()
        gateway.deletedEventIds.clear()

        store.bookings[5] = store.bookings.getValue(5).copy(status = BookingStatus.CANCELLED, dirty = true, updatedAt = 200)
        val pushed = sync.pushBooking(5)

        assertTrue(pushed)
        assertTrue(gateway.eventsOf(1000).isEmpty())
        assertTrue(gateway.eventsOf(1001).isEmpty())
        assertTrue(gateway.eventsOf(1002).isEmpty())
        assertEquals(setOf(sharedEventId, room1EventId), gateway.deletedEventIds.toSet())
        assertTrue("All links of the cancelled booking must be removed", store.linksOf(5).isEmpty())
        val cancelled = store.bookings.getValue(5)
        assertEquals(BookingStatus.CANCELLED, cancelled.status)
        assertFalse("Cleared dirty after all copies were deleted", cancelled.dirty)
        assertEquals(sig(cancelled), cancelled.lastSyncedSignature)
        assertEquals(200L, cancelled.updatedAt)
    }

    // ------------------------------------------------------- 6. external edit

    @Test
    fun externalEditInRoomCalendarUpdatesBookingAndRepushesOtherCopiesWithoutLoop() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1, room2)
        store.seedBooking(
            booking(
                id = 1, unitId = 1L, guest = "Ramesh", phone = "98765 43210", notes = "Late arrival",
                start = day(2026, 12, 1), end = day(2026, 12, 3), dirty = true, updatedAt = 100
            )
        )
        val sync = manager(store, gateway, settings)
        sync.syncAll()
        val sharedEventId = gateway.eventsOf(1000).keys.single()
        val room1EventId = gateway.eventsOf(1001).keys.single()
        assertEquals(sharedEventId, 500L)

        // Somebody edits the Room 1 calendar event: title guest gets " · ", dates/status/totals change,
        // and the human Phone:/Notes: lines are missing.
        val editedFooter = "hd:v1;id=1;in=2026-12-02;out=2026-12-04;status=TENTATIVE;total=6000;advance=2500;adults=3;children=1;source=WHATSAPP"
        gateway.seedEvent(
            calendarId = 1001L,
            eventId = room1EventId,
            startEpochDay = day(2026, 12, 2),
            endEpochDay = day(2026, 12, 4),
            title = "Ramesh \u00B7 Patil \u00B7 Room 1",
            description = "Edited elsewhere without phone or notes.\n\n--- homestay diary ---\n$editedFooter",
            status = BookingStatus.TENTATIVE
        )
        gateway.upsertCalls.clear()
        gateway.deletedEventIds.clear()

        val report = sync.syncAll()

        assertEquals(1, report.updatedFromCalendar)
        // An external edit marks the booking dirty, so every target copy is rewritten once: the
        // edited Room 1 event is updated in place (no duplicate) and the shared copy catches up.
        assertEquals(2, report.pushed)
        assertEquals(setOf(1000L, 1001L), gateway.upsertCalls.map { it.calendarId }.toSet())
        assertEquals("Room 1 event must be updated in place, never duplicated", 1, gateway.eventsOf(1001).size)
        assertEquals(room1EventId, gateway.upsertCalls.first { it.calendarId == 1001L }.existingEventId)
        val editedBooking = store.bookings.getValue(1)
        assertEquals("Ramesh \u00B7 Patil", editedBooking.guestName)
        assertEquals("98765 43210", editedBooking.phone) // kept when the human line is missing
        assertEquals("Late arrival", editedBooking.notes) // kept when the human line is missing
        assertEquals(1L, editedBooking.unitId)
        assertEquals(day(2026, 12, 2), editedBooking.checkInEpochDay)
        assertEquals(day(2026, 12, 4), editedBooking.checkOutEpochDay)
        assertEquals(BookingStatus.TENTATIVE, editedBooking.status)
        assertEquals(6000L, editedBooking.totalAmount)
        assertEquals(2500L, editedBooking.advanceAmount)
        assertEquals(3, editedBooking.adults)
        assertEquals(1, editedBooking.children)
        assertEquals(BookingSource.WHATSAPP, editedBooking.source)
        assertFalse(editedBooking.dirty)
        assertEquals(now, editedBooking.updatedAt)
        val newSignature = sig(editedBooking)
        assertEquals(newSignature, editedBooking.lastSyncedSignature)
        assertEquals(newSignature, store.bookingEvents.getValue(1L to "room:1").syncedSignature)
        assertEquals(newSignature, store.bookingEvents.getValue(1L to "shared").syncedSignature)
        val sharedEvent = gateway.eventsOf(1000).getValue(sharedEventId)
        assertEquals("Ramesh \u00B7 Patil \u00B7 Room 1", sharedEvent.title)
        assertEquals(BookingStatus.TENTATIVE, sharedEvent.status)
        assertTrue(sharedEvent.description.contains("Total: Rs 6000, Advance: Rs 2500, Balance: Rs 3500"))

        // Second sync: the edited Room 1 copy, the repushed shared copy and the booking agree; no loop.
        gateway.upsertCalls.clear()
        gateway.deletedEventIds.clear()
        val second = sync.syncAll()
        assertTrue("No writes on an already reconciled sync", gateway.upsertCalls.isEmpty())
        assertEquals(0, second.updatedFromCalendar)
        assertEquals(0, second.pushed)
        assertEquals(0, second.importedFromCalendar)
        assertEquals(0, second.cancelledFromCalendarDeletion)
        assertNull(second.warning)
        assertTrue(second.message.contains("Everything is up to date"))
        assertEquals(now, settings.lastSync)
    }

    // ------------------------------------------------------- 7. import from a room calendar

    @Test
    fun eventCreatedDirectlyInRoomCalendarImportsIntoThatRoomAndIsCopiedToSharedInSameSync() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1, room2)
        // The title names another room, but the event lives in Room 1's calendar, so Room 1 wins.
        gateway.seedEvent(
            calendarId = 1001L,
            eventId = 701L,
            startEpochDay = day(2026, 12, 10),
            endEpochDay = day(2026, 12, 12),
            title = "Walk In \u00B7 Room 2",
            description = "Phone: 9000000000",
            status = BookingStatus.CONFIRMED
        )
        val sync = manager(store, gateway, settings)

        val report = sync.syncAll()

        assertEquals(1, report.importedFromCalendar)
        assertEquals(1, report.pushed)
        val imported = store.bookings.values.single()
        assertEquals(1L, imported.unitId) // Room 1 slot wins over the title suffix
        assertEquals("Walk In", imported.guestName)
        assertEquals("9000000000", imported.phone)
        assertEquals(BookingSource.OTHER, imported.source)
        assertFalse(imported.dirty)
        assertEquals(sig(imported), imported.lastSyncedSignature)
        assertEquals(setOf("room:1", "shared"), store.linksOf(imported.id).map { it.slotKey }.toSet())
        assertEquals(1, gateway.eventsOf(1001).size)
        assertEquals(1, gateway.eventsOf(1000).size)
        assertTrue(gateway.eventsOf(1002).isEmpty())
        assertEquals("Only the missing shared copy is written", listOf(1000L), gateway.upsertCalls.map { it.calendarId })
        assertEquals("Walk In \u00B7 Room 1", gateway.eventsOf(1000).values.single().title)
        assertEquals(now, settings.lastSync)

        // No further writes on the next sync.
        gateway.upsertCalls.clear()
        val second = sync.syncAll()
        assertTrue(gateway.upsertCalls.isEmpty())
        assertEquals(0, second.importedFromCalendar)
        assertEquals(0, second.pushed)
    }

    // ------------------------------------------------------- 8. calendar-side deletion & guard

    @Test
    fun singleMissingEventInRoomCalendarCancelsBookingAndDeletesSharedCopy() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1, room2)
        val asha = booking(id = 1, unitId = 1L, guest = "Asha", start = day(2026, 12, 1), end = day(2026, 12, 3), dirty = true, updatedAt = 100)
        val bina = booking(id = 2, unitId = 1L, guest = "Bina", start = day(2026, 12, 5), end = day(2026, 12, 7), dirty = true, updatedAt = 100)
        store.seedBooking(asha).seedBooking(bina)
        val sync = manager(store, gateway, settings)
        sync.syncAll()
        val ashaSharedEvent = eventIdWithFooter(gateway, 1000L, 1L)!!
        val binaSharedEvent = eventIdWithFooter(gateway, 1000L, 2L)!!
        val binaRoom1Event = eventIdWithFooter(gateway, 1001L, 2L)!!
        assertEquals(2, gateway.eventsOf(1000).size)
        assertEquals(2, gateway.eventsOf(1001).size)

        // The user deletes only Bina's event from the Room 1 calendar; Asha's event stays.
        gateway.eventsByCalendar.getValue(1001L).remove(binaRoom1Event)
        gateway.upsertCalls.clear()
        gateway.deletedEventIds.clear()

        val report = sync.syncAll()

        assertNull(report.warning)
        assertEquals(1, report.cancelledFromCalendarDeletion)
        assertEquals(BookingStatus.CONFIRMED, store.bookings.getValue(1).status)
        val cancelled = store.bookings.getValue(2)
        assertEquals(BookingStatus.CANCELLED, cancelled.status)
        assertFalse("Copies were deleted in phase 3", cancelled.dirty)
        assertTrue("Cancelled booking has no links left", store.linksOf(2).isEmpty())
        assertEquals(setOf(ashaSharedEvent), gateway.eventsOf(1000).keys)
        assertEquals("Bina's shared copy is deleted", true, gateway.deletedEventIds.contains(binaSharedEvent))
        assertEquals(1, gateway.eventsOf(1001).size)
        assertEquals(1L, BookingSync.parseDescription(gateway.eventsOf(1001).values.single().description).bookingId)
        assertTrue(store.linksOf(1).isNotEmpty())
        assertEquals(now, settings.lastSync)
    }

    @Test
    fun emptyRoomCalendarWithLinkedBookingsWarnsAndOverrideCancelsAfterConfirmation() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1)
        store.seedBooking(booking(id = 1, unitId = 1L, dirty = true, updatedAt = 100))
        val sync = manager(store, gateway, settings)
        sync.syncAll()
        settings.lastSync = 777L // sentinel: a warned sync must not advance it
        // Empty Room 1 calendar while the shared copy and both links still exist.
        gateway.eventsByCalendar.getValue(1001L).clear()
        gateway.upsertCalls.clear()

        val guarded = sync.syncAll()

        assertNotNull(guarded.warning)
        assertTrue(guarded.message.contains("looks out of sync"))
        assertEquals(0, guarded.cancelledFromCalendarDeletion)
        assertEquals(1, guarded.missingLinkedEvents)
        val pendingWarning = sync.outOfSync.value
        assertNotNull(pendingWarning)
        assertEquals(1, pendingWarning!!.missingCount)
        assertEquals(BookingStatus.CONFIRMED, store.bookings.getValue(1).status)
        assertEquals(777L, settings.lastSync)
        assertEquals(setOf("shared", "room:1"), store.linksOf(1).map { it.slotKey }.toSet())
        assertEquals(1, gateway.eventsOf(1000).size)

        // A normal retry still sees the empty calendar and still cancels nothing.
        val retried = sync.syncAll()
        assertNotNull(retried.warning)
        assertEquals(0, retried.cancelledFromCalendarDeletion)
        assertEquals(BookingStatus.CONFIRMED, store.bookings.getValue(1).status)

        // The user explicitly accepts the deletions.
        gateway.deletedEventIds.clear()
        val forced = sync.syncAll(ignoreMissingGuard = true)

        assertNull(forced.warning)
        assertEquals(1, forced.cancelledFromCalendarDeletion)
        assertNull(sync.outOfSync.value)
        val cancelled = store.bookings.getValue(1)
        assertEquals(BookingStatus.CANCELLED, cancelled.status)
        assertFalse(cancelled.dirty)
        assertTrue(store.linksOf(1).isEmpty())
        assertTrue("Shared copy is deleted in phase 3", gateway.eventsOf(1000).isEmpty())
        assertEquals(now, settings.lastSync)
    }

    // ------------------------------------------------------- per-slot validation / read failure

    @Test
    fun invalidRoomSlotIsSkippedWhileOtherSlotsSyncAndBookingStaysDirty() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1)
        gateway.validationByCalendarId[1001L] = CalendarValidation(false, "The connected calendar has changed.")
        store.seedBooking(booking(id = 1, unitId = 1L, dirty = true, updatedAt = 100))
        val sync = manager(store, gateway, settings)

        val report = sync.syncAll()

        assertTrue(report.needsReconnect)
        assertFalse(report.connected.not())
        assertEquals(listOf("room:1"), report.needsReconnectSlots)
        assertEquals(listOf(1000L), gateway.upsertCalls.map { it.calendarId })
        assertTrue(gateway.eventsOf(1001).isEmpty())
        assertEquals(1, gateway.eventsOf(1000).size)
        assertEquals(setOf("shared"), store.linksOf(1).map { it.slotKey }.toSet())
        assertTrue("Booking is still dirty until the Room 1 copy exists", store.bookings.getValue(1).dirty)
        assertEquals(0L, settings.lastSync)
        assertTrue(report.message.contains("need reconnecting"))
        assertEquals(mapOf("room:1" to "The connected calendar has changed."), sync.checkSlotConnections())

        // After the slot is fixed the dirty booking rewrites its target copies once (so a room
        // rename reaches Room 1 too), the Room 1 copy now exists and dirty clears.
        gateway.validationByCalendarId.remove(1001L)
        gateway.upsertCalls.clear()
        val second = sync.syncAll()

        assertFalse(second.needsReconnect)
        assertEquals(setOf(1000L, 1001L), gateway.upsertCalls.map { it.calendarId }.toSet())
        assertEquals(setOf("shared", "room:1"), store.linksOf(1).map { it.slotKey }.toSet())
        assertFalse(store.bookings.getValue(1).dirty)
        assertEquals(now, settings.lastSync)

        // A further sync with no changes writes nothing.
        gateway.upsertCalls.clear()
        val third = sync.syncAll()
        assertTrue(gateway.upsertCalls.isEmpty())
        assertEquals(0, third.pushed)
    }

    @Test
    fun unreadableSlotIsSkippedEntirelyAndDoesNotAdvanceLastSync() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1)
        val booking = booking(id = 1, unitId = 1L, dirty = true, updatedAt = 100)
        store.seedBooking(booking)
        val sync = manager(store, gateway, settings)
        sync.syncAll()
        settings.lastSync = 555L
        // Room 1 calendar becomes unreadable and its event appears missing to a naive reader.
        gateway.unreadableCalendars.add(1001L)
        gateway.eventsByCalendar.getValue(1001L).clear()
        gateway.upsertCalls.clear()

        val report = sync.syncAll()

        assertTrue(report.readFailed)
        assertNull(report.warning)
        assertEquals(0, report.cancelledFromCalendarDeletion)
        assertEquals(BookingStatus.CONFIRMED, store.bookings.getValue(1).status)
        assertEquals(setOf("shared", "room:1"), store.linksOf(1).map { it.slotKey }.toSet())
        assertEquals("Shared calendar is still processed", 1, gateway.eventsOf(1000).size)
        assertEquals(555L, settings.lastSync)
        assertEquals(0, gateway.upsertCalls.size)
    }

    // ------------------------------------------------------- 9. tombstones per calendar

    @Test
    fun deleteWhileRoomSlotDisconnectedThenReconnectDeletesEventAndNeverReimports() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1, room2)
        store.seedBooking(booking(id = 1, unitId = 1L, guest = "Deleted Guest", dirty = true, updatedAt = 100))
        val sync = manager(store, gateway, settings)
        sync.syncAll()
        val sharedEventId = gateway.eventsOf(1000).keys.single()
        val room1EventId = gateway.eventsOf(1001).keys.single()

        // Room 1's calendar becomes unreachable (needs reconnect) while shared stays valid.
        gateway.validationByCalendarId[1001L] = CalendarValidation(false, "Reconnect Room 1")
        val deleted = sync.deleteBooking(store.bookings.getValue(1))

        assertFalse("Room 1 event could not be deleted yet", deleted)
        assertTrue(store.bookings.isEmpty())
        assertTrue("Links are removed with the booking", store.bookingEvents.keys.none { it.first == 1L })
        assertNotNull("Marker stays while a per-calendar tombstone is pending", store.tombstones[1])
        assertEquals(setOf(1L to 1001L), store.deletedEvents.keys)
        assertEquals(room1EventId, store.deletedEvents.getValue(1L to 1001L).eventId)
        assertTrue(gateway.eventsOf(1000).isEmpty())
        assertTrue(gateway.deletedEventIds.contains(sharedEventId))
        assertTrue("Orphan Room 1 event still exists", gateway.eventsOf(1001).containsKey(room1EventId))

        // Reconnect the same Room 1 calendar: the tombstoned event is deleted, never imported.
        gateway.validationByCalendarId.remove(1001L)
        sync.connectSlot(room1)
        gateway.deletedEventIds.clear()
        gateway.upsertCalls.clear()
        val report = sync.syncAll()

        assertTrue(store.bookings.isEmpty())
        assertTrue("Tombstoned event must be deleted", gateway.eventsOf(1001).isEmpty())
        assertTrue("No re-import of the deleted booking", gateway.upsertCalls.isEmpty())
        assertEquals(1, report.deletedTombstonedEvents)
        assertEquals(0, report.importedFromCalendar)
        assertTrue("Tombstone rows and marker are pruned", store.deletedEvents.isEmpty() && store.tombstones.isEmpty())
        assertTrue(gateway.deletedEventIds.contains(room1EventId))
        assertEquals(now, settings.lastSync)
    }

    @Test
    fun deleteWithoutLinksLeavesNoTombstones() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1)
        store.seedBooking(booking(id = 1, unitId = 1L, dirty = true, updatedAt = 100))
        // No sync yet: the booking has no calendar copies.
        val deleted = manager(store, gateway, settings).deleteBooking(store.bookings.getValue(1))

        assertTrue(deleted)
        assertTrue(store.bookings.isEmpty())
        assertTrue(store.tombstones.isEmpty())
        assertTrue(store.deletedEvents.isEmpty())
        assertTrue(gateway.deletedEventIds.isEmpty())
    }

    @Test
    fun tombstoneRowsArePrunedByAgeForOtherCalendarsButNeverForConnectedOnes() = runBlocking {
        val dayMs = 24L * 60 * 60 * 1000
        val laterNow = 40L * dayMs
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared) // connected calendar 1000
        // Marker 71: old row for calendar 999 (not connected) -> row expired, marker pruned.
        store.seedTombstone(DeletedBookingEntity(71, null, null, deletedAt = laterNow - 40 * dayMs))
        store.seedDeletedEvent(DeletedBookingEventEntity(71, 999L, 701L, "u", deletedAt = laterNow - 40 * dayMs))
        // Marker 72: old row for the connected calendar 1000 -> kept until confirmed deleted.
        store.seedTombstone(DeletedBookingEntity(72, null, null, deletedAt = laterNow - 40 * dayMs))
        store.seedDeletedEvent(DeletedBookingEventEntity(72, 1000L, 702L, "u", deletedAt = laterNow - 40 * dayMs))
        // Marker 73: recent row for calendar 999 -> kept.
        store.seedTombstone(DeletedBookingEntity(73, null, null, deletedAt = laterNow - 5 * dayMs))
        store.seedDeletedEvent(DeletedBookingEventEntity(73, 999L, 703L, "u", deletedAt = laterNow - 5 * dayMs))
        // The connected calendar still contains event 702, and deleting it fails in this pass.
        gateway.seedEvent(
            calendarId = 1000L, eventId = 702L,
            startEpochDay = day(2026, 12, 1), endEpochDay = day(2026, 12, 3),
            title = "Old deleted guest", description = "Old event body"
        )
        gateway.deleteSucceeds = false

        val report = CalendarSyncManager(store, gateway, settings, clock = { laterNow }).syncAll()

        // Row 72 is old, but it belongs to the connected calendar and its event still exists with a failed delete:
        // the age rule must NOT prune it. Row 71 (calendar 999) is expired and its marker pruned.
        assertEquals(setOf(72L, 73L), store.tombstones.keys)
        assertEquals(setOf(72L to 1000L, 73L to 999L), store.deletedEvents.keys)
        assertEquals(1, report.prunedExpiredTombstones)
        assertEquals(1, report.prunedTombstones) // marker 71
        assertEquals(1, report.tombstoneDeleteFailures)
        assertNull(report.warning)
        assertEquals("Tombstone delete failure keeps the sync unclean", 0L, settings.lastSync)
        assertEquals(1, gateway.queryCounts[1000L])

        // With no connected calendars left, the old row for calendar 1000 is eventually forgotten too.
        gateway.deleteSucceeds = true
        settings.slots = emptyList()
        val laterAgain = laterNow + dayMs
        val disconnected = CalendarSyncManager(store, gateway, settings, clock = { laterAgain }).syncAll()

        assertFalse(disconnected.connected)
        assertEquals(setOf(73L), store.tombstones.keys)
        assertEquals(setOf(73L to 999L), store.deletedEvents.keys)
        assertEquals(1, disconnected.prunedExpiredTombstones)
        assertEquals(1, disconnected.prunedTombstones) // marker 72
        assertEquals(1, gateway.queryCalls) // no query once nothing is connected
    }

    // ------------------------------------------------------- 10. connect slot behaviour

    @Test
    fun reconnectSameSlotKeepsItsLinksAndAdoptsExistingEventsWithoutDuplicates() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1)
        store.seedBooking(booking(id = 1, unitId = 1L, dirty = true, updatedAt = 100))
        val sync = manager(store, gateway, settings)
        sync.syncAll()
        val sharedEventId = gateway.eventsOf(1000).keys.single()
        val room1EventId = gateway.eventsOf(1001).keys.single()
        val room1EventBefore = gateway.eventsOf(1001).getValue(room1EventId)

        // Reconnect Room 1 to the same calendar: links are kept (shared and parked Room 1 link).
        val result = sync.connectSlot(room1.copy(displayName = "Homestay Diary \u2014 Room 1"))
        assertTrue(result.ok)
        assertEquals(setOf("shared", "room:1"), store.linksOf(1).map { it.slotKey }.toSet())
        assertEquals(1001L, settings.slots.firstOrNull { it.slotKey == "room:1" }?.calendarId)
        gateway.upsertCalls.clear()
        gateway.deletedEventIds.clear()

        val report = sync.syncAll()

        // The existing links are already current: nothing is rewritten, duplicated or imported.
        assertEquals(1, gateway.eventsOf(1001).size)
        assertEquals(room1EventId, gateway.eventsOf(1001).keys.single())
        assertTrue("No redundant write on reconnect", gateway.upsertCalls.isEmpty())
        assertEquals(room1EventBefore, gateway.eventsOf(1001).getValue(room1EventId))
        assertEquals(sharedEventId, gateway.eventsOf(1000).keys.single())
        assertEquals(setOf("shared", "room:1"), store.linksOf(1).map { it.slotKey }.toSet())
        assertEquals(0, report.pushed)
        assertEquals(0, report.importedFromCalendar)
        assertEquals(1, store.bookings.size)
        assertFalse(store.bookings.getValue(1).dirty)
        assertEquals(now, settings.lastSync)
    }

    // ------------------------------------------------------- concurrent edit during push (CAS loop)

    @Test
    fun concurrentEditDuringPushIsRepushedAcrossSlotsAndNotLost() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1)
        store.seedBooking(booking(id = 7, unitId = 1L, guest = "Old Name", phone = "90000 00000", dirty = true, updatedAt = 100))
        var editedDuringFirstPush = false
        gateway.onUpsert = { calendarId, _, booking ->
            if (!editedDuringFirstPush && calendarId == 1000L && booking.guestName == "Old Name") {
                editedDuringFirstPush = true
                // Simulate a newer revision being saved while the calendar write is in flight.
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
        // Each calendar still has exactly one event, adopted and updated in place after the CAS miss.
        assertEquals(1, gateway.eventsOf(1000).size)
        assertEquals(1, gateway.eventsOf(1001).size)
        // Old revision written to both slots, CAS failed, then the new revision rewritten to both slots.
        assertEquals(4, gateway.upsertCalls.size)
        assertEquals("New Name", gateway.upsertCalls.last().guestName)
        // First attempt inserts into both slots; after the CAS miss the retry updates those same events.
        assertNull(gateway.upsertCalls[0].existingEventId)
        assertNull(gateway.upsertCalls[1].existingEventId)
        assertNotNull(gateway.upsertCalls[2].existingEventId)
        assertNotNull(gateway.upsertCalls[3].existingEventId)
        val finalBooking = store.bookings.getValue(7)
        assertEquals("New Name", finalBooking.guestName)
        assertEquals("91111 22222", finalBooking.phone)
        assertEquals(7000L, finalBooking.totalAmount)
        assertFalse(finalBooking.dirty)
        assertEquals(200L, finalBooking.updatedAt)
        val expectedSignature = sig(finalBooking)
        for (slot in listOf(shared, room1)) {
            val event = gateway.eventsOf(slot.calendarId).values.single()
            assertTrue("Event in ${slot.slotKey} must carry the newer guest", event.title.startsWith("New Name"))
            assertTrue(event.description.contains("Total: Rs 7000"))
            assertEquals(expectedSignature, store.bookingEvents.getValue(7L to slot.slotKey).syncedSignature)
        }
        assertNull(report.warning)
        assertEquals(0, report.failedPushes)
        assertEquals(now, settings.lastSync)
    }

    // ======================================================= Fix 1: parked links (disconnect)

    @Test
    fun deletedBookingIsNotResurrectedWhenRoomSlotIsDisconnectedThenReconnected() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1)
        store.seedBooking(booking(id = 1, unitId = 1L, guest = "Deleted Guest", dirty = true, updatedAt = 100))
        val sync = manager(store, gateway, settings)
        sync.syncAll()
        val sharedEventId = gateway.eventsOf(1000).keys.single()
        val room1EventId = gateway.eventsOf(1001).keys.single()

        // Disconnect Room 1: its link is parked, not discarded.
        sync.removeSlot("room:1")
        assertTrue(settings.slots.none { it.slotKey == "room:1" })
        assertEquals(
            "The removed slot's link must be parked, not discarded",
            setOf("shared", "room:1"),
            store.linksOf(1).map { it.slotKey }.toSet()
        )

        // Delete the booking while Room 1 is disconnected: the parked calendar gets a tombstone row.
        gateway.deletedEventIds.clear()
        val allDeleted = sync.deleteBooking(store.bookings.getValue(1))
        assertFalse("Room 1 copy cannot be deleted while its slot is disconnected", allDeleted)
        assertTrue(store.bookings.isEmpty())
        assertTrue(store.linksOf(1).isEmpty())
        assertNotNull("Marker stays while the parked calendar tombstone exists", store.tombstones[1])
        assertEquals(setOf(1L to 1001L), store.deletedEvents.keys)
        assertEquals(room1EventId, store.deletedEvents.getValue(1L to 1001L).eventId)
        assertTrue(gateway.eventsOf(1000).isEmpty())
        assertTrue(gateway.deletedEventIds.contains(sharedEventId))
        assertTrue("Orphan Room 1 event still exists", gateway.eventsOf(1001).containsKey(room1EventId))

        // Syncs while disconnected neither import the deleted booking nor drop the pending tombstone.
        gateway.upsertCalls.clear()
        val quiet = sync.syncAll()
        assertTrue(gateway.upsertCalls.isEmpty())
        assertTrue(store.bookings.isEmpty())
        assertEquals(0, quiet.importedFromCalendar)
        assertEquals(setOf(1L to 1001L), store.deletedEvents.keys)
        assertNotNull(store.tombstones[1])

        // Reconnect the same Room 1 calendar: the tombstoned orphan is deleted, never imported.
        gateway.deletedEventIds.clear()
        gateway.upsertCalls.clear()
        assertTrue(sync.connectSlot(room1).ok)
        val report = sync.syncAll()

        assertTrue("Deleted booking must not be re-imported", store.bookings.isEmpty())
        assertTrue("Tombstoned Room 1 event must be deleted", gateway.eventsOf(1001).isEmpty())
        assertTrue(gateway.deletedEventIds.contains(room1EventId))
        assertTrue(gateway.upsertCalls.isEmpty())
        assertEquals(1, report.deletedTombstonedEvents)
        assertEquals(0, report.importedFromCalendar)
        assertTrue("Tombstone rows and marker are pruned", store.deletedEvents.isEmpty() && store.tombstones.isEmpty())
        assertNull(report.warning)
        assertEquals(now, settings.lastSync)
    }

    @Test
    fun disconnectedDeleteThenReconnectWithEventAlreadyRemovedCleansTombstoneWithoutReimport() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1)
        store.seedBooking(booking(id = 1, unitId = 1L, guest = "Leaving Guest", start = day(2026, 12, 1), end = day(2026, 12, 3), dirty = true, updatedAt = 100))
        store.seedBooking(booking(id = 2, unitId = 1L, guest = "Staying Guest", start = day(2026, 12, 5), end = day(2026, 12, 7), dirty = true, updatedAt = 100))
        val sync = manager(store, gateway, settings)
        sync.syncAll()
        val leavingRoom1Event = eventIdWithFooter(gateway, 1001L, 1L)!!
        val stayingRoom1Event = eventIdWithFooter(gateway, 1001L, 2L)!!

        sync.removeSlot("room:1")
        sync.deleteBooking(store.bookings.getValue(1))
        assertNotNull(store.tombstones[1])
        assertEquals(setOf(1L to 1001L), store.deletedEvents.keys)

        // The orphan event was already removed by hand from Room 1's calendar; another booking's
        // event is still there, so the read is not an empty-calendar glitch.
        gateway.eventsByCalendar.getValue(1001L).remove(leavingRoom1Event)
        gateway.deletedEventIds.clear()
        gateway.upsertCalls.clear()
        assertTrue(sync.connectSlot(room1).ok)
        val report = sync.syncAll()

        assertTrue("Deleted booking stays deleted", store.bookings.keys == setOf(2L))
        assertTrue("Confirmed-absent tombstone row is pruned", store.deletedEvents.isEmpty())
        assertTrue("Marker is pruned once no rows remain", store.tombstones.isEmpty())
        assertEquals(0, report.importedFromCalendar)
        assertEquals(0, report.deletedTombstonedEvents)
        assertEquals(setOf(stayingRoom1Event), gateway.eventsOf(1001).keys)
        assertTrue(gateway.upsertCalls.isEmpty())
        assertEquals(BookingStatus.CONFIRMED, store.bookings.getValue(2).status)
    }

    @Test
    fun cancellingBookingWithParkedLinkLeavesOldCalendarAloneThenReconnectDeletesCopy() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1)
        store.seedBooking(booking(id = 1, unitId = 1L, dirty = true, updatedAt = 100))
        val sync = manager(store, gateway, settings)
        sync.syncAll()
        val room1EventId = gateway.eventsOf(1001).keys.single()

        sync.removeSlot("room:1")
        gateway.deletedEventIds.clear()
        gateway.upsertCalls.clear()
        store.bookings[1] = store.bookings.getValue(1).copy(
            status = BookingStatus.CANCELLED, dirty = true, updatedAt = 200
        )
        assertTrue(sync.pushBooking(1))

        assertTrue("Shared copy is deleted", gateway.eventsOf(1000).isEmpty())
        assertTrue("Parked calendar is not touched", gateway.eventsOf(1001).containsKey(room1EventId))
        assertFalse(gateway.deletedEventIds.contains(room1EventId))
        assertEquals(setOf("room:1"), store.linksOf(1).map { it.slotKey }.toSet())
        val cancelled = store.bookings.getValue(1)
        assertEquals(BookingStatus.CANCELLED, cancelled.status)
        assertFalse("Parked link does not block clearing dirty", cancelled.dirty)

        gateway.upsertCalls.clear()
        gateway.deletedEventIds.clear()
        val quiet = sync.syncAll()
        assertTrue(gateway.upsertCalls.isEmpty())
        assertTrue(gateway.deletedEventIds.isEmpty())
        assertEquals(0, quiet.pushed)

        // Reconnecting the same calendar: the cancelled booking's parked copy is deleted, not imported.
        assertTrue(sync.connectSlot(room1).ok)
        val report = sync.syncAll()
        assertTrue(gateway.eventsOf(1001).isEmpty())
        assertTrue(gateway.deletedEventIds.contains(room1EventId))
        assertTrue(store.bookings.getValue(1).status == BookingStatus.CANCELLED)
        assertTrue(store.linksOf(1).isEmpty())
        assertEquals(0, report.importedFromCalendar)
        assertEquals(0, report.deletedTombstonedEvents)
        assertTrue(report.warning == null)
    }

    @Test
    fun movingBookingWhileRoomSlotIsParkedLetsReconnectDeleteTheOldCopy() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1, room2)
        store.seedBooking(booking(id = 1, unitId = 1L, dirty = true, updatedAt = 100))
        val sync = manager(store, gateway, settings)
        sync.syncAll()
        val oldRoom1EventId = gateway.eventsOf(1001).keys.single()

        sync.removeSlot("room:1")
        gateway.deletedEventIds.clear()
        gateway.upsertCalls.clear()
        store.bookings[1] = store.bookings.getValue(1).copy(unitId = 2L, dirty = true, updatedAt = 200)
        assertTrue(sync.pushBooking(1))

        // Move pushed to Room 2 + shared only; the parked Room 1 event is left alone.
        assertEquals(setOf(1000L, 1002L), gateway.upsertCalls.map { it.calendarId }.toSet())
        assertEquals("Ramesh \u00B7 Room 2", gateway.eventsOf(1002).values.single().title)
        assertEquals("Ramesh \u00B7 Room 2", gateway.eventsOf(1000).values.single().title)
        assertTrue(gateway.eventsOf(1001).containsKey(oldRoom1EventId))
        assertFalse(gateway.deletedEventIds.contains(oldRoom1EventId))
        assertEquals(setOf("shared", "room:2", "room:1"), store.linksOf(1).map { it.slotKey }.toSet())
        assertFalse(store.bookings.getValue(1).dirty)

        // Reconnect Room 1: the booking is no longer in Room 1, so its parked copy is deleted then.
        assertTrue(sync.connectSlot(room1).ok)
        gateway.deletedEventIds.clear()
        gateway.upsertCalls.clear()
        val report = sync.syncAll()
        assertTrue("Old Room 1 copy is deleted on reconnect", gateway.eventsOf(1001).isEmpty())
        assertTrue(gateway.deletedEventIds.contains(oldRoom1EventId))
        assertEquals(setOf("shared", "room:2"), store.linksOf(1).map { it.slotKey }.toSet())
        assertEquals(1, gateway.eventsOf(1000).size)
        assertEquals(1, gateway.eventsOf(1002).size)
        assertEquals(0, report.importedFromCalendar)
        assertTrue(gateway.upsertCalls.isEmpty())
    }

    @Test
    fun reconnectingSlotToDifferentCalendarReplacesParkedLinkWithoutTouchingOldCalendar() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1)
        store.seedBooking(booking(id = 1, unitId = 1L, dirty = true, updatedAt = 100))
        val sync = manager(store, gateway, settings)
        sync.syncAll()
        val oldRoom1EventId = gateway.eventsOf(1001).keys.single()

        sync.removeSlot("room:1")
        val newCalendarSlot = room1.copy(calendarId = 2001L, displayName = "New Room 1 Calendar")
        assertTrue(sync.connectSlot(newCalendarSlot).ok)
        gateway.deletedEventIds.clear()
        gateway.upsertCalls.clear()

        val report = sync.syncAll()

        assertEquals(listOf(2001L), gateway.upsertCalls.map { it.calendarId })
        assertEquals("Room 1", gateway.eventsOf(2001).values.single().title.substringAfterLast(" \u00B7 "))
        assertEquals("Old calendar event is left behind", setOf(oldRoom1EventId), gateway.eventsOf(1001).keys)
        assertFalse(gateway.deletedEventIds.contains(oldRoom1EventId))
        assertEquals(oldRoom1EventId, gateway.eventsOf(1001).keys.single())
        val link = store.bookingEvents.getValue(1L to "room:1")
        assertEquals(2001L, link.calendarId)
        assertEquals(1, report.pushed)
        assertEquals(0, report.importedFromCalendar)
        assertFalse(store.bookings.getValue(1).dirty)
        assertEquals(now, settings.lastSync)
    }

    @Test
    fun parkedLinkDoesNotKeepAnActiveBookingDirtyOrPending() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1)
        store.seedBooking(booking(id = 1, unitId = 1L, guest = "Ramesh", dirty = true, updatedAt = 100))
        val sync = manager(store, gateway, settings)
        sync.syncAll()
        val room1EventId = gateway.eventsOf(1001).keys.single()
        val room1EventBefore = gateway.eventsOf(1001).getValue(room1EventId)

        sync.removeSlot("room:1")
        gateway.deletedEventIds.clear()
        gateway.upsertCalls.clear()
        store.bookings[1] = store.bookings.getValue(1).copy(guestName = "Ramesh Patil", dirty = true, updatedAt = 200)

        assertTrue(sync.pushBooking(1))

        val booking = store.bookings.getValue(1)
        assertFalse("Parked link must not keep dirty", booking.dirty)
        assertEquals("Ramesh Patil \u00B7 Room 1", gateway.eventsOf(1000).values.single().title)
        assertEquals(room1EventBefore, gateway.eventsOf(1001).getValue(room1EventId))
        assertTrue(gateway.deletedEventIds.isEmpty())
        assertEquals(setOf("shared", "room:1"), store.linksOf(1).map { it.slotKey }.toSet())

        gateway.upsertCalls.clear()
        val next = sync.syncAll()
        assertTrue("No pending work from the parked link", gateway.upsertCalls.isEmpty())
        assertEquals(0, next.pushed)
    }

    // ======================================================= Fix 2: tombstone confirmation guard

    @Test
    fun pendingTombstoneRowSurvivesEmptyCalendarReadAndIsConfirmedLater() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared)
        store.seedTombstone(DeletedBookingEntity(1, null, null, deletedAt = now, calendarId = null))
        store.seedDeletedEvent(DeletedBookingEventEntity(1, 1000L, 701L, "u701", deletedAt = now))
        val sync = manager(store, gateway, settings)

        val first = sync.syncAll()

        assertTrue("Empty read must not confirm pending tombstone rows", store.deletedEvents.containsKey(1L to 1000L))
        assertNotNull("Marker survives with its pending row", store.tombstones[1])
        assertTrue(gateway.deletedEventIds.isEmpty())
        assertEquals(0, first.deletedTombstonedEvents)

        // Next sync with the event visible: it is deleted and the row + marker are removed.
        gateway.seedEvent(
            calendarId = 1000L, eventId = 701L,
            startEpochDay = day(2026, 12, 1), endEpochDay = day(2026, 12, 3),
            title = "Deleted Guest", description = "Old event body"
        )
        val second = sync.syncAll()

        assertTrue(gateway.eventsOf(1000).isEmpty())
        assertEquals(1, second.deletedTombstonedEvents)
        assertTrue(store.deletedEvents.isEmpty())
        assertTrue(store.tombstones.isEmpty())
        assertTrue(gateway.deletedEventIds.contains(701L))
        assertTrue(store.bookings.isEmpty())
    }

    @Test
    fun multipleTombstoneRowsAreNotConfirmedFromAPartialCalendarRead() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared)
        for (id in 1L..3L) {
            store.seedTombstone(DeletedBookingEntity(id, null, null, deletedAt = now, calendarId = null))
            store.seedDeletedEvent(DeletedBookingEventEntity(id, 1000L, 700L + id, "u${700 + id}", deletedAt = now))
        }
        // Only event 701 (booking 1) is visible; 702 and 703 are absent -> more than one absent row
        // and all pending rows would be confirmed -> partial-read guard skips the absent rows.
        gateway.seedEvent(
            calendarId = 1000L, eventId = 701L,
            startEpochDay = day(2026, 12, 1), endEpochDay = day(2026, 12, 3),
            title = "Deleted Guest 1", description = "Old event body 1"
        )
        val sync = manager(store, gateway, settings)

        val first = sync.syncAll()

        assertEquals(1, first.deletedTombstonedEvents) // event 701 was present and deleted
        assertTrue(gateway.eventsOf(1000).isEmpty())
        assertEquals(setOf(2L to 1000L, 3L to 1000L), store.deletedEvents.keys)
        assertEquals(setOf(2L, 3L), store.tombstones.keys)

        // Next sync with the other two events visible: they are deleted and rows/markers pruned.
        gateway.seedEvent(
            calendarId = 1000L, eventId = 702L,
            startEpochDay = day(2026, 12, 5), endEpochDay = day(2026, 12, 7),
            title = "Deleted Guest 2", description = "Old event body 2"
        )
        gateway.seedEvent(
            calendarId = 1000L, eventId = 703L,
            startEpochDay = day(2026, 12, 9), endEpochDay = day(2026, 12, 11),
            title = "Deleted Guest 3", description = "Old event body 3"
        )
        val second = sync.syncAll()

        assertEquals(2, second.deletedTombstonedEvents)
        assertTrue(store.deletedEvents.isEmpty())
        assertTrue(store.tombstones.isEmpty())
        assertTrue(store.bookings.isEmpty())
        assertTrue(gateway.eventsOf(1000).isEmpty())
    }

    @Test
    fun tombstoneRowsAreConfirmedWhenTheAbsentShareIsSmall() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared)
        // Six current linked events in the shared calendar.
        for (i in 1..6) {
            val b = booking(id = 100L + i, unitId = 1L, guest = "Guest $i", start = day(2026, 12, 1), end = day(2026, 12, 2), dirty = false, updatedAt = 100)
            store.seedBooking(b)
            seedLinked(store, gateway, b, shared, eventId = 800L + i, unitName = "Room 1")
        }
        // Two pending tombstone rows whose events are absent: 2 <= 25% of (6 linked + 2 pending).
        for (id in 1L..2L) {
            store.seedTombstone(DeletedBookingEntity(id, null, null, deletedAt = now, calendarId = null))
            store.seedDeletedEvent(DeletedBookingEventEntity(id, 1000L, 700L + id, "u${700 + id}", deletedAt = now))
        }
        val sync = manager(store, gateway, settings)
        val report = sync.syncAll()

        assertTrue("Small absent share is confirmed", store.deletedEvents.isEmpty())
        assertTrue(store.tombstones.isEmpty())
        assertEquals(0, report.deletedTombstonedEvents)
        assertEquals(setOf(101L, 102L, 103L, 104L, 105L, 106L), store.bookings.keys)
        assertTrue(gateway.upsertCalls.isEmpty())
        assertEquals(6, gateway.eventsOf(1000).size)
        assertNull(report.warning)
    }

    // ======================================================= Fix 3: room rename

    @Test
    fun renamingRoomRewritesEventTitlesInEveryTargetCalendar() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1, room2)
        store.seedBooking(booking(id = 1, unitId = 1L, guest = "Ramesh", dirty = true, updatedAt = 100))
        val sync = manager(store, gateway, settings)
        sync.syncAll()
        assertEquals("Ramesh \u00B7 Room 1", gateway.eventsOf(1000).values.single().title)
        assertEquals("Ramesh \u00B7 Room 1", gateway.eventsOf(1001).values.single().title)
        val sharedEventId = gateway.eventsOf(1000).keys.single()
        val room1EventId = gateway.eventsOf(1001).keys.single()

        // Same effect as HomestayRepository.updateUnit: room renamed, its bookings marked dirty.
        store.units[1] = store.units.getValue(1).copy(name = "Suite 1")
        store.bookings[1] = store.bookings.getValue(1).copy(dirty = true, updatedAt = 200)
        gateway.upsertCalls.clear()

        val report = sync.syncAll()

        assertEquals(setOf(1000L, 1001L), gateway.upsertCalls.map { it.calendarId }.toSet())
        assertEquals(2, report.pushed)
        assertEquals("Ramesh \u00B7 Suite 1", gateway.eventsOf(1000).getValue(sharedEventId).title)
        assertEquals("Ramesh \u00B7 Suite 1", gateway.eventsOf(1001).getValue(room1EventId).title)
        assertEquals("Events updated in place", setOf(sharedEventId), gateway.eventsOf(1000).keys)
        assertEquals("Events updated in place", setOf(room1EventId), gateway.eventsOf(1001).keys)
        assertFalse(store.bookings.getValue(1).dirty)

        gateway.upsertCalls.clear()
        val second = sync.syncAll()
        assertTrue("Rename is pushed exactly once", gateway.upsertCalls.isEmpty())
        assertEquals(0, second.pushed)
        assertEquals("Ramesh \u00B7 Suite 1", gateway.eventsOf(1000).getValue(sharedEventId).title)
        assertEquals("Ramesh \u00B7 Suite 1", gateway.eventsOf(1001).getValue(room1EventId).title)
    }

    // ======================================================= Fix 4: legacy markers without event id

    @Test
    fun legacyMarkerWithoutEventIdSuppressesFooterEventsInEveryCalendarAndIsPrunedAfterDeletion() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1)
        // v0.2 marker from a booking deleted while the calendar was disconnected: no event id at all.
        store.seedTombstone(DeletedBookingEntity(50, null, null, deletedAt = now, calendarId = null))
        val footer = "hd:v1;id=50;in=2026-12-10;out=2026-12-12;status=CONFIRMED;total=5000;advance=2000;adults=2;children=0;source=CALL"
        gateway.seedEvent(
            calendarId = 1000L, eventId = 1900L,
            startEpochDay = day(2026, 12, 10), endEpochDay = day(2026, 12, 12),
            title = "Deleted Guest \u00B7 Room 1",
            description = "Old event\n\n--- homestay diary ---\n$footer"
        )
        gateway.seedEvent(
            calendarId = 1001L, eventId = 1901L,
            startEpochDay = day(2026, 12, 10), endEpochDay = day(2026, 12, 12),
            title = "Deleted Guest \u00B7 Room 1",
            description = "Old event\n\n--- homestay diary ---\n$footer"
        )
        val sync = manager(store, gateway, settings)

        val report = sync.syncAll()

        assertTrue("Deleted booking must never be imported", store.bookings.isEmpty())
        assertEquals(2, report.deletedTombstonedEvents)
        assertEquals(0, report.importedFromCalendar)
        assertTrue(gateway.eventsOf(1000).isEmpty())
        assertTrue(gateway.eventsOf(1001).isEmpty())
        assertTrue("Unknown-event row removed after real deletion", store.deletedEvents.isEmpty())
        assertTrue("Marker pruned when its rows are gone", store.tombstones.isEmpty())
        assertNull(report.warning)

        gateway.upsertCalls.clear()
        val again = sync.syncAll()
        assertTrue(store.bookings.isEmpty())
        assertEquals(0, again.importedFromCalendar)
        assertTrue(gateway.upsertCalls.isEmpty())
    }

    @Test
    fun legacyMarkerWithoutEventIdSurvivesUntilThirtyDayExpiryThenMarkerIsPruned() = runBlocking {
        val dayMs = 24L * 60 * 60 * 1000
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared)
        store.seedTombstone(DeletedBookingEntity(50, null, null, deletedAt = now - 31 * dayMs, calendarId = null))

        val report = manager(store, gateway, settings).syncAll()

        assertEquals(1, report.prunedExpiredTombstones)
        assertTrue(store.deletedEvents.isEmpty())
        assertTrue("Marker is pruned once its expired row is gone", store.tombstones.isEmpty())
        assertTrue(gateway.upsertCalls.isEmpty())
        assertTrue(store.bookings.isEmpty())
    }

    @Test
    fun legacyUnknownRowIsNotConfirmedByEmptyCalendarReads() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared)
        store.seedTombstone(DeletedBookingEntity(60, null, null, deletedAt = now, calendarId = null))
        val sync = manager(store, gateway, settings)

        val first = sync.syncAll()
        assertEquals(setOf(60L to -1L), store.deletedEvents.keys)
        assertNotNull(store.tombstones[60])
        assertEquals(0, first.deletedTombstonedEvents)

        // Repeated empty reads never auto-confirm the unknown-event row by absence.
        val second = sync.syncAll()
        assertEquals(setOf(60L to -1L), store.deletedEvents.keys)
        assertNotNull(store.tombstones[60])
        assertEquals(0, second.deletedTombstonedEvents)
        assertTrue(store.bookings.isEmpty())
    }

    // ======================================================= Fix 5: deferred migration

    @Test
    fun legacyMigrationIsDeferredUntilASharedSlotIsConnected() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(emptyList())
        val base = booking(id = 1, unitId = 1L, dirty = false, updatedAt = 100)
        val legacyBooking = base.copy(
            calendarEventId = 501L,
            calendarEventUid = "u501",
            lastSyncedSignature = sig(base)
        )
        store.seedBooking(legacyBooking)
        store.seedTombstone(DeletedBookingEntity(10, 801L, "u801", deletedAt = now - 1000, calendarId = 1000L))
        gateway.seedEvent(
            calendarId = 1000L, eventId = 501L,
            startEpochDay = base.checkInEpochDay, endEpochDay = base.checkOutEpochDay,
            title = BookingSync.titleFor(base.guestName, base.status, "Room 1"),
            description = BookingSync.encodeDescription(base),
            status = base.status
        )
        val sync = manager(store, gateway, settings)

        val before = sync.syncAll()
        assertFalse(before.connected)
        assertTrue("Nothing is migrated while no shared slot exists", store.bookingEvents.isEmpty())
        assertTrue(store.deletedEvents.isEmpty())
        assertEquals(501L, store.bookings.getValue(1).calendarEventId)
        assertEquals(801L, store.tombstones.getValue(10).calendarEventId)

        // A later shared-calendar connect performs the migration.
        settings.slots = listOf(shared)
        val after = sync.syncAll()

        val link = store.bookingEvents.getValue(1L to "shared")
        assertEquals(1000L, link.calendarId)
        assertEquals(501L, link.eventId)
        assertEquals("uid-501", link.eventUid) // adopted event uid
        assertNull(store.bookings.getValue(1).calendarEventId)
        assertNull(store.bookings.getValue(1).calendarEventUid)
        assertTrue(store.deletedEvents.isEmpty()) // event 801 was absent and events were visible
        assertTrue(store.tombstones.isEmpty())
        assertNull(after.warning)
        assertTrue("Migration adopts the existing booking event", gateway.upsertCalls.isEmpty())
        assertEquals(now, settings.lastSync)
    }

    // ======================================================= Fix 7: per-slot accept deletions

    @Test
    fun acceptingDeletionsOverridesOnlyTheSlotThatWarned() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1)
        store.seedBooking(booking(id = 1, unitId = 1L, guest = "Room One", start = day(2026, 12, 1), end = day(2026, 12, 3), dirty = true, updatedAt = 100))
        store.seedBooking(booking(id = 2, unitId = 2L, guest = "Room Two", start = day(2026, 12, 5), end = day(2026, 12, 7), dirty = true, updatedAt = 100))
        val sync = manager(store, gateway, settings)
        sync.syncAll()

        // Room 1's calendar goes empty: only its booking is linked there, so the guard warns for room:1.
        gateway.eventsByCalendar.getValue(1001L).clear()
        val warned = sync.syncAll()
        assertNotNull(warned.warning)
        val pending = sync.outOfSync.value
        assertNotNull(pending)
        assertEquals(setOf("room:1"), pending!!.slotKeys)
        assertEquals(1, pending.missingCount)
        assertEquals(BookingStatus.CONFIRMED, store.bookings.getValue(1).status)
        assertEquals(BookingStatus.CONFIRMED, store.bookings.getValue(2).status)

        // Meanwhile the shared calendar also looks empty (a different calendar, not confirmed yet).
        gateway.eventsByCalendar.getValue(1000L).clear()

        // Accepting the Room 1 warning overrides the guard for room:1 only.
        val accepted = sync.syncAll(overrideSlotKeys = setOf("room:1"))

        assertEquals(1, accepted.cancelledFromCalendarDeletion)
        assertEquals(BookingStatus.CANCELLED, store.bookings.getValue(1).status)
        assertEquals(
            "Shared calendar guard must not be overridden: Room 2 booking stays active",
            BookingStatus.CONFIRMED,
            store.bookings.getValue(2).status
        )
        assertNotNull("Shared calendar still produces its own warning", accepted.warning)
        assertEquals(setOf("shared"), sync.outOfSync.value?.slotKeys)
        assertTrue(store.linksOf(1).isEmpty())
        assertEquals(setOf("shared"), store.linksOf(2).map { it.slotKey }.toSet())
    }

    // ======================================================= Fix 8: duplicate calendar rejection

    @Test
    fun connectingCalendarAlreadyUsedByAnotherSlotIsRejectedWithoutReassigningIt() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1)
        val sync = manager(store, gateway, settings)

        // Room 2 tries to use the shared calendar.
        val rejectedShared = sync.connectSlot(
            room2.copy(
                calendarId = shared.calendarId,
                accountName = shared.accountName,
                accountType = shared.accountType,
                displayName = shared.displayName,
                ownerAccount = shared.ownerAccount
            )
        )
        assertFalse(rejectedShared.ok)
        assertNotNull(rejectedShared.error)
        assertTrue(rejectedShared.error!!.contains("shared calendar"))
        assertEquals(setOf("shared", "room:1"), settings.slots.map { it.slotKey }.toSet())
        assertEquals(1000L, settings.slots.first { it.slotKey == "shared" }.calendarId)
        assertTrue(settings.slots.none { it.slotKey == "room:2" })

        // Room 2 tries to use Room 1's calendar: rejected, naming Room 1, Room 1 untouched.
        val rejectedRoom = sync.connectSlot(room2.copy(calendarId = 1001L))
        assertFalse(rejectedRoom.ok)
        assertTrue(rejectedRoom.error!!.contains("Room 1"))
        assertEquals(1001L, settings.slots.first { it.slotKey == "room:1" }.calendarId)
        assertTrue(settings.slots.none { it.slotKey == "room:2" })

        // Reconnecting a slot to its own calendar and using a free calendar are allowed.
        assertTrue(sync.connectSlot(room1).ok)
        assertTrue(sync.connectSlot(room2.copy(calendarId = 1002L)).ok)
        assertEquals(1002L, settings.slots.first { it.slotKey == "room:2" }.calendarId)
        assertEquals(setOf(1000L, 1001L, 1002L), settings.slots.map { it.calendarId }.toSet())
    }

    // ======================================================= orphan marker pruning

    @Test
    fun orphanMarkerWithoutLegacyColumnsIsPrunedAfterMigrationCompleted() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared)
        val sync = manager(store, gateway, settings)
        sync.syncAll() // completes the one-time migration

        store.seedTombstone(DeletedBookingEntity(74, null, null, deletedAt = now))
        gateway.upsertCalls.clear()
        val report = sync.syncAll()

        assertNull("Marker with no rows and no legacy columns is an orphan", store.tombstones[74])
        assertEquals(1, report.prunedTombstones)
        assertTrue(store.deletedEvents.isEmpty())
    }

    // ======================================================= v0.4.0: "Share only dates" privacy mode

    @Test
    fun privacySlotGetsBookedTitleAndMinimalFooterWhileSharedKeepsFullDetails() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val privacyRoom = room1.copy(shareOnlyDates = true)
        val settings = settings(shared, privacyRoom)
        store.seedBooking(
            booking(
                id = 1, unitId = 1L, guest = "Ramesh", phone = "98765 43210", notes = "Late arrival",
                start = day(2026, 12, 1), end = day(2026, 12, 3), total = 5000, advance = 2000,
                adults = 2, source = BookingSource.CALL, dirty = true, updatedAt = 100
            )
        )
        val sync = manager(store, gateway, settings)

        val report = sync.syncAll()

        val privacyEvent = gateway.eventsOf(1001).values.single()
        assertEquals("Booked \u00B7 Room 1", privacyEvent.title)
        assertEquals(
            "--- homestay diary ---\nhd:v1;id=1;in=2026-12-01;out=2026-12-03;status=CONFIRMED",
            privacyEvent.description
        )
        assertFalse(privacyEvent.description.contains("Ramesh"))
        assertFalse(privacyEvent.description.contains("98765"))
        assertFalse(privacyEvent.description.contains("Phone:"))
        assertFalse(privacyEvent.description.contains("Total:"))
        assertFalse(privacyEvent.description.contains("Notes:"))
        assertFalse(privacyEvent.description.contains("total="))
        assertFalse(privacyEvent.description.contains("source="))

        val sharedEvent = gateway.eventsOf(1000).values.single()
        assertEquals("Ramesh \u00B7 Room 1", sharedEvent.title)
        assertTrue(sharedEvent.description.contains("Phone: 98765 43210"))
        assertTrue(sharedEvent.description.contains("Total: Rs 5000"))
        assertTrue(sharedEvent.description.contains("Notes: Late arrival"))
        assertTrue(sharedEvent.description.contains("total=5000"))
        assertTrue(sharedEvent.description.contains("source=CALL"))

        val privacyCall = gateway.upsertCalls.first { it.calendarId == 1001L }
        val sharedCall = gateway.upsertCalls.first { it.calendarId == 1000L }
        assertTrue(privacyCall.shareOnlyDates)
        assertFalse(sharedCall.shareOnlyDates)
        assertEquals(2, report.pushed)
        val updated = store.bookings.getValue(1)
        assertFalse(updated.dirty)
        // Both links store the canonical full signature, regardless of the slot's content mode.
        val canonical = sig(updated)
        assertEquals(canonical, store.bookingEvents.getValue(1L to "shared").syncedSignature)
        assertEquals(canonical, store.bookingEvents.getValue(1L to "room:1").syncedSignature)

        gateway.upsertCalls.clear()
        val second = sync.syncAll()
        assertTrue("A privacy slot must not churn on repeat sync", gateway.upsertCalls.isEmpty())
        assertEquals(0, second.updatedFromCalendar)
        assertEquals(0, second.pushed)
        assertEquals("Booked \u00B7 Room 1", gateway.eventsOf(1001).values.single().title)
    }

    @Test
    fun holdsStayTentativeAndBookedInPrivacyCalendar() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1.copy(shareOnlyDates = true))
        store.seedBooking(
            booking(
                id = 2, unitId = 1L, guest = "", dirty = true, updatedAt = 100,
                status = BookingStatus.TENTATIVE
            )
        )
        val sync = manager(store, gateway, settings)

        sync.syncAll()

        val privacyEvent = gateway.eventsOf(1001).values.single()
        assertEquals("Booked \u00B7 Room 1", privacyEvent.title)
        assertEquals(BookingStatus.TENTATIVE, privacyEvent.status)
        assertTrue(privacyEvent.description.contains("status=TENTATIVE"))
        val sharedEvent = gateway.eventsOf(1000).values.single()
        assertEquals("Hold \u00B7 Room 1", sharedEvent.title)
        assertEquals(BookingStatus.TENTATIVE, sharedEvent.status)
    }

    @Test
    fun privacySlotPullDoesNotChurnAndExternalDateChangePropagatesInBothContentModes() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1.copy(shareOnlyDates = true))
        store.seedBooking(
            booking(
                id = 1, unitId = 1L, guest = "Ramesh", phone = "98765 43210", notes = "Late arrival",
                start = day(2026, 12, 1), end = day(2026, 12, 3), total = 5000, advance = 2000,
                adults = 2, source = BookingSource.CALL, dirty = true, updatedAt = 100
            )
        )
        val sync = manager(store, gateway, settings)
        sync.syncAll()
        val sharedEventId = gateway.eventsOf(1000).keys.single()
        val room1EventId = gateway.eventsOf(1001).keys.single()

        // Its own minimal event matches: no update, no dirty, no write.
        gateway.upsertCalls.clear()
        val quiet = sync.syncAll()
        assertEquals(0, quiet.updatedFromCalendar)
        assertEquals(0, quiet.pushed)
        assertTrue(gateway.upsertCalls.isEmpty())
        assertFalse(store.bookings.getValue(1).dirty)
        assertEquals("Ramesh", store.bookings.getValue(1).guestName)

        // Somebody moves the dates in Room 1's (privacy) calendar: title stays "Booked \u00B7 Room 1".
        gateway.seedEvent(
            calendarId = 1001L,
            eventId = room1EventId,
            startEpochDay = day(2026, 12, 2),
            endEpochDay = day(2026, 12, 5),
            title = "Booked \u00B7 Room 1",
            description = "--- homestay diary ---\nhd:v1;id=1;in=2026-12-02;out=2026-12-05;status=CONFIRMED",
            status = BookingStatus.CONFIRMED
        )
        gateway.upsertCalls.clear()

        val report = sync.syncAll()

        assertEquals(1, report.updatedFromCalendar)
        assertEquals(2, report.pushed)
        val updated = store.bookings.getValue(1)
        assertEquals(day(2026, 12, 2), updated.checkInEpochDay)
        assertEquals(day(2026, 12, 5), updated.checkOutEpochDay)
        assertEquals("Ramesh", updated.guestName) // placeholder "Booked" did not overwrite the guest
        assertEquals("98765 43210", updated.phone)
        assertEquals("Late arrival", updated.notes)
        assertEquals(5000L, updated.totalAmount)
        assertEquals(2000L, updated.advanceAmount)
        assertEquals(2, updated.adults)
        assertEquals(BookingSource.CALL, updated.source)
        assertFalse(updated.dirty)

        val sharedEvent = gateway.eventsOf(1000).getValue(sharedEventId)
        assertEquals("Ramesh \u00B7 Room 1", sharedEvent.title)
        assertTrue(sharedEvent.description.contains("Check-in: 2026-12-02"))
        assertTrue(sharedEvent.description.contains("Check-out: 2026-12-05"))
        assertTrue(sharedEvent.description.contains("Phone: 98765 43210"))
        assertTrue(sharedEvent.description.contains("Total: Rs 5000"))
        assertEquals(setOf(sharedEventId), gateway.eventsOf(1000).keys)

        val privacyEvent = gateway.eventsOf(1001).getValue(room1EventId)
        assertEquals("Booked \u00B7 Room 1", privacyEvent.title)
        assertTrue(privacyEvent.description.contains("hd:v1;id=1;in=2026-12-02;out=2026-12-05;status=CONFIRMED"))
        assertFalse(privacyEvent.description.contains("Ramesh"))
        assertFalse(privacyEvent.description.contains("98765"))
        assertFalse(privacyEvent.description.contains("Total:"))
        assertEquals(setOf(room1EventId), gateway.eventsOf(1001).keys)

        val canonical = sig(updated)
        assertEquals(canonical, store.bookingEvents.getValue(1L to "shared").syncedSignature)
        assertEquals(canonical, store.bookingEvents.getValue(1L to "room:1").syncedSignature)

        gateway.upsertCalls.clear()
        val settled = sync.syncAll()
        assertTrue(gateway.upsertCalls.isEmpty())
        assertEquals(0, settled.updatedFromCalendar)
        assertEquals(0, settled.pushed)
    }

    @Test
    fun togglingPrivacyRewritesOnlyThatSlotBothWays() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1)
        store.seedBooking(booking(id = 1, unitId = 1L, guest = "Ramesh", dirty = true, updatedAt = 100))
        val sync = manager(store, gateway, settings)
        sync.syncAll()
        assertEquals("Ramesh \u00B7 Room 1", gateway.eventsOf(1001).values.single().title)
        val sharedBefore = gateway.eventsOf(1000).values.single()
        gateway.upsertCalls.clear()

        // Privacy on: only the Room 1 links are marked stale and rewritten.
        assertTrue(sync.setSlotPrivacy("room:1", true))
        assertTrue(settings.slots.first { it.slotKey == "room:1" }.shareOnlyDates)
        assertNull(store.bookingEvents.getValue(1L to "room:1").syncedSignature)
        assertNotNull(store.bookingEvents.getValue(1L to "shared").syncedSignature)
        val onReport = sync.syncAll()

        assertEquals(1, onReport.pushed)
        assertEquals(listOf(1001L), gateway.upsertCalls.map { it.calendarId })
        assertTrue(gateway.upsertCalls.single().shareOnlyDates)
        assertEquals("Booked \u00B7 Room 1", gateway.eventsOf(1001).values.single().title)
        assertFalse(gateway.eventsOf(1001).values.single().description.contains("Phone:"))
        assertEquals("Ramesh \u00B7 Room 1", gateway.eventsOf(1000).values.single().title)
        assertEquals(sharedBefore, gateway.eventsOf(1000).values.single())
        val canonical = sig(store.bookings.getValue(1))
        assertEquals(canonical, store.bookingEvents.getValue(1L to "room:1").syncedSignature)

        gateway.upsertCalls.clear()
        assertTrue(sync.syncAll().pushed == 0)
        assertTrue(gateway.upsertCalls.isEmpty())

        // Privacy off: only Room 1 is rewritten back to full details.
        assertTrue(sync.setSlotPrivacy("room:1", false))
        assertFalse(settings.slots.first { it.slotKey == "room:1" }.shareOnlyDates)
        assertNull(store.bookingEvents.getValue(1L to "room:1").syncedSignature)
        val offReport = sync.syncAll()

        assertEquals(1, offReport.pushed)
        assertEquals(listOf(1001L), gateway.upsertCalls.map { it.calendarId })
        assertFalse(gateway.upsertCalls.single().shareOnlyDates)
        val roomEvent = gateway.eventsOf(1001).values.single()
        assertEquals("Ramesh \u00B7 Room 1", roomEvent.title)
        assertTrue(roomEvent.description.contains("Phone: 98765 43210"))
        assertTrue(roomEvent.description.contains("Total: Rs 5000"))
        assertEquals(sharedBefore, gateway.eventsOf(1000).values.single())
        assertEquals(canonical, store.bookingEvents.getValue(1L to "room:1").syncedSignature)

        gateway.upsertCalls.clear()
        assertTrue(sync.syncAll().pushed == 0)
        assertTrue(gateway.upsertCalls.isEmpty())
        // A slot that is not connected cannot be toggled.
        assertFalse(sync.setSlotPrivacy("room:2", true))
    }

    @Test
    fun unknownEventInPrivacySlotStillImportsAndBlocksDates() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(room1.copy(shareOnlyDates = true))
        gateway.seedEvent(
            calendarId = 1001L,
            eventId = 701L,
            startEpochDay = day(2026, 12, 10),
            endEpochDay = day(2026, 12, 12),
            title = "Walk-in \u00B7 Room 1",
            description = "Phone: 9000000000",
            status = BookingStatus.CONFIRMED
        )
        val sync = manager(store, gateway, settings)

        val report = sync.syncAll()

        assertEquals(1, report.importedFromCalendar)
        val imported = store.bookings.values.single()
        assertEquals(1L, imported.unitId)
        assertEquals("Walk-in", imported.guestName)
        assertEquals(day(2026, 12, 10), imported.checkInEpochDay)
        assertEquals(day(2026, 12, 12), imported.checkOutEpochDay)

        val candidate = BookingEntity(
            unitId = 1L,
            guestName = "New Guest",
            checkInEpochDay = day(2026, 12, 10),
            checkOutEpochDay = day(2026, 12, 11),
            status = BookingStatus.CONFIRMED
        )
        val conflicts = ConflictChecker.findConflicts(
            candidate = candidate,
            excludeBookingId = null,
            bookings = store.bookings.values.toList(),
            blocks = emptyList(),
            unitNames = mapOf(1L to "Room 1")
        )
        assertTrue("Imported privacy-calendar event must block overlapping bookings", conflicts.isNotEmpty())
    }

    // ======================================================= v0.4.0 audit fixes

    private fun seedMinimalPrivacyEvent(
        store: InMemoryCalendarSyncStore,
        gateway: FakeCalendarGateway,
        booking: BookingEntity,
        slot: CalendarSlot,
        eventId: Long,
        linkSignature: String?,
        withLink: Boolean = true
    ) {
        gateway.seedEvent(
            calendarId = slot.calendarId,
            eventId = eventId,
            startEpochDay = booking.checkInEpochDay,
            endEpochDay = booking.checkOutEpochDay,
            title = BookingSync.privacyTitleFor(booking, "Room 1"),
            description = BookingSync.encodePrivateDescription(booking),
            status = booking.status
        )
        if (withLink) {
            store.seedBookingEvent(
                BookingEventEntity(
                    bookingId = booking.id,
                    slotKey = slot.slotKey,
                    calendarId = slot.calendarId,
                    eventId = eventId,
                    eventUid = "uid-$eventId",
                    syncedSignature = linkSignature
                )
            )
        }
    }

    @Test
    fun minimalBookedEventOnNonPrivacySlotKeepsExistingGuestWithoutChurn() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1) // non-privacy slots
        val b = booking(
            id = 1, unitId = 1L, guest = "Ramesh", phone = "98765 43210", notes = "Late arrival",
            start = day(2026, 12, 1), end = day(2026, 12, 3), total = 5000, advance = 2000,
            adults = 2, source = BookingSource.CALL, dirty = false, updatedAt = 100
        )
        store.seedBooking(b)
        // Shared copy has full details and its link is current.
        gateway.seedEvent(
            calendarId = 1000L, eventId = 500L,
            startEpochDay = b.checkInEpochDay, endEpochDay = b.checkOutEpochDay,
            title = "Ramesh \u00B7 Room 1",
            description = BookingSync.encodeDescription(b),
            status = b.status
        )
        store.seedBookingEvent(BookingEventEntity(1, "shared", 1000L, 500L, "uid-500", sig(b)))
        // Room 1 is NOT privacy, yet it holds a stale privacy-formatted event whose link claims current.
        seedMinimalPrivacyEvent(store, gateway, b, room1, eventId = 501L, linkSignature = sig(b))

        val report = manager(store, gateway, settings).syncAll()

        val stored = store.bookings.getValue(1)
        assertEquals("Booked placeholder must never overwrite the real guest", "Ramesh", stored.guestName)
        assertEquals("98765 43210", stored.phone)
        assertEquals("Late arrival", stored.notes)
        assertEquals(5000L, stored.totalAmount)
        assertEquals(2000L, stored.advanceAmount)
        assertEquals(2, stored.adults)
        assertEquals(BookingSource.CALL, stored.source)
        assertFalse(stored.dirty)
        assertEquals(0, report.updatedFromCalendar)
        assertEquals(0, report.pushed)
        assertEquals(1, gateway.eventsOf(1000).size)
        assertEquals(1, gateway.eventsOf(1001).size)

        gateway.upsertCalls.clear()
        val second = manager(store, gateway, settings).syncAll()
        assertTrue("Second sync must be a no-op", gateway.upsertCalls.isEmpty())
        assertEquals(0, second.updatedFromCalendar)
        assertEquals(0, second.pushed)
        assertEquals("Ramesh", store.bookings.getValue(1).guestName)
    }

    @Test
    fun minimalBookedEventWithClearedLinkOnNonPrivacySlotIsRepairedWithoutChangingGuest() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1)
        val b = booking(
            id = 1, unitId = 1L, guest = "Ramesh", phone = "98765 43210", notes = "Late arrival",
            start = day(2026, 12, 1), end = day(2026, 12, 3), total = 5000, advance = 2000,
            adults = 2, source = BookingSource.CALL, dirty = false, updatedAt = 100
        )
        store.seedBooking(b)
        gateway.seedEvent(
            calendarId = 1000L, eventId = 500L,
            startEpochDay = b.checkInEpochDay, endEpochDay = b.checkOutEpochDay,
            title = "Ramesh \u00B7 Room 1",
            description = BookingSync.encodeDescription(b),
            status = b.status
        )
        store.seedBookingEvent(BookingEventEntity(1, "shared", 1000L, 500L, "uid-500", sig(b)))
        // No Room 1 link at all: the minimal privacy event is found by its footer id and updated.
        seedMinimalPrivacyEvent(store, gateway, b, room1, eventId = 501L, linkSignature = null, withLink = false)

        val sync = manager(store, gateway, settings)
        val report = sync.syncAll()

        val stored = store.bookings.getValue(1)
        assertEquals("Ramesh", stored.guestName)
        assertFalse(stored.dirty)
        assertEquals(0, report.updatedFromCalendar)
        // The non-privacy slot was repaired to full details in place (same event id).
        assertEquals(setOf(501L), gateway.eventsOf(1001).keys)
        val roomEvent = gateway.eventsOf(1001).getValue(501L)
        assertEquals("Ramesh \u00B7 Room 1", roomEvent.title)
        assertTrue(roomEvent.description.contains("Phone: 98765 43210"))
        assertEquals("Ramesh \u00B7 Room 1", gateway.eventsOf(1000).getValue(500L).title)

        gateway.upsertCalls.clear()
        val second = sync.syncAll()
        assertTrue("Second sync must be a no-op", gateway.upsertCalls.isEmpty())
        assertEquals(0, second.updatedFromCalendar)
        assertEquals(0, second.pushed)
    }

    @Test
    fun privacyPushFailureThenPullOnNonPrivacySlotPreservesGuestAndRetries() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1.copy(shareOnlyDates = true))
        val b = booking(
            id = 1, unitId = 1L, guest = "Ramesh", phone = "98765 43210", notes = "Late arrival",
            dirty = true, updatedAt = 100
        )
        store.seedBooking(b)
        val sync = manager(store, gateway, settings)
        sync.syncAll()
        val room1EventId = gateway.eventsOf(1001).keys.single()
        assertEquals("Booked \u00B7 Room 1", gateway.eventsOf(1001).getValue(room1EventId).title)

        // Privacy turned off; before the rewrite reaches Room 1, its push fails.
        assertTrue(sync.setSlotPrivacy("room:1", false))
        gateway.failUpsertCalendars.add(1001L)
        gateway.upsertCalls.clear()

        val failed = sync.syncAll()

        assertEquals(1, failed.failedPushes)
        assertEquals(0, failed.updatedFromCalendar)
        val stored = store.bookings.getValue(1)
        assertEquals("Booked placeholder from the stale privacy event must not overwrite the guest", "Ramesh", stored.guestName)
        assertEquals("98765 43210", stored.phone)
        assertEquals("Late arrival", stored.notes)
        assertEquals(5000L, stored.totalAmount)
        assertFalse(stored.dirty)
        assertEquals("Room 1 still holds the old privacy event until the retry succeeds", "Booked \u00B7 Room 1", gateway.eventsOf(1001).getValue(room1EventId).title)
        assertEquals("Ramesh \u00B7 Room 1", gateway.eventsOf(1000).values.single().title)
        assertEquals(0, gateway.eventsOf(1000).keys.count { it != 500L })

        // The failed push is retried on the next sync and rewrites full details into Room 1.
        gateway.failUpsertCalendars.clear()
        gateway.upsertCalls.clear()
        val retried = sync.syncAll()

        assertEquals(1, retried.pushed)
        assertEquals(listOf(1001L), gateway.upsertCalls.map { it.calendarId })
        assertFalse(gateway.upsertCalls.single().shareOnlyDates)
        val repaired = gateway.eventsOf(1001).getValue(room1EventId)
        assertEquals("Ramesh \u00B7 Room 1", repaired.title)
        assertTrue(repaired.description.contains("Phone: 98765 43210"))
        assertTrue(repaired.description.contains("Total: Rs 5000"))
        assertEquals("Ramesh", store.bookings.getValue(1).guestName)
        assertEquals(0, retried.updatedFromCalendar)

        gateway.upsertCalls.clear()
        val settled = sync.syncAll()
        assertTrue(gateway.upsertCalls.isEmpty())
        assertEquals(0, settled.pushed)
        assertEquals(0, settled.updatedFromCalendar)
    }

    @Test
    fun rememberedPrivacySurvivesDisconnectAndReconnectSameCalendar() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = FakeSyncSettings(emptyList())
        store.seedBooking(booking(id = 1, unitId = 1L, guest = "First Guest", phone = "98765 43210", dirty = true, updatedAt = 100))
        val sync = manager(store, gateway, settings)

        assertTrue(sync.connectSlot(room1.copy(shareOnlyDates = true)).ok)
        assertEquals(true, settings.calendarPrivacyDefaults[1001L])
        sync.syncAll()
        assertEquals("Booked \u00B7 Room 1", gateway.eventsOf(1001).values.single().title)
        assertFalse(gateway.eventsOf(1001).values.single().description.contains("98765"))

        sync.removeSlot("room:1")
        assertEquals(true, settings.calendarPrivacyDefaults[1001L]) // memory survives disconnect
        assertTrue(settings.slots.none { it.slotKey == "room:1" })

        // Reconnect the same calendar with a fresh default slot (shareOnlyDates = false).
        val reconnect = sync.connectSlot(room1)
        assertTrue(reconnect.ok)
        val saved = settings.slots.first { it.slotKey == "room:1" }
        assertEquals("Remembered privacy mode must be applied on reconnect", true, saved.shareOnlyDates)
        assertEquals(true, settings.calendarPrivacyDefaults[1001L])

        // A new booking pushed after reconnect must not leak guest details into the public calendar.
        store.seedBooking(booking(id = 2, unitId = 1L, guest = "New Guest", phone = "90000 00000", dirty = true, updatedAt = 200))
        gateway.upsertCalls.clear()
        sync.syncAll()

        assertTrue("Booked \u00B7 Room 1", gateway.eventsOf(1001).values.any { it.title == "Booked \u00B7 Room 1" })
        assertEquals(2, gateway.eventsOf(1001).size)
        for (event in gateway.eventsOf(1001).values) {
            assertFalse(event.title.contains("New Guest"))
            assertFalse(event.title.contains("First Guest"))
            assertFalse(event.description.contains("90000 00000"))
            assertFalse(event.description.contains("98765 43210"))
            assertFalse(event.description.contains("Phone:"))
        }
        assertTrue(gateway.upsertCalls.none { it.shareOnlyDates.not() })
    }

    @Test
    fun persistedSyncedPrivacyMarkerDetectsOutOfBandChangeAndUpdatesAfterRewrite() = runBlocking {
        val store = baseStore()
        val gateway = FakeCalendarGateway()
        val settings = settings(shared, room1)
        store.seedBooking(booking(id = 1, unitId = 1L, guest = "Ramesh", dirty = true, updatedAt = 100))
        val sync = manager(store, gateway, settings)
        sync.syncAll()
        assertEquals("Ramesh \u00B7 Room 1", gateway.eventsOf(1001).values.single().title)
        // After a normal sync the persisted marker matches the slot's privacy mode (false).
        assertEquals(false, settings.slots.first { it.slotKey == "room:1" }.syncedShareOnlyDates)

        // Out-of-band change (for example a restored/edited setting): privacy=true, marker still false.
        settings.slots = settings.slots.map { slot ->
            if (slot.slotKey == "room:1") slot.copy(shareOnlyDates = true) else slot
        }
        gateway.upsertCalls.clear()

        val report = sync.syncAll()

        assertEquals(1, report.pushed)
        assertEquals(listOf(1001L), gateway.upsertCalls.map { it.calendarId })
        assertTrue(gateway.upsertCalls.single().shareOnlyDates)
        assertEquals("Booked \u00B7 Room 1", gateway.eventsOf(1001).values.single().title)
        assertFalse(gateway.eventsOf(1001).values.single().description.contains("Phone:"))
        assertEquals("Ramesh \u00B7 Room 1", gateway.eventsOf(1000).values.single().title)
        val storedSlot = settings.slots.first { it.slotKey == "room:1" }
        assertEquals(true, storedSlot.shareOnlyDates)
        assertEquals("Marker is updated after the rewrite", true, storedSlot.syncedShareOnlyDates)

        gateway.upsertCalls.clear()
        val second = sync.syncAll()
        assertTrue("Second sync is stable and writes nothing", gateway.upsertCalls.isEmpty())
        assertEquals(0, second.updatedFromCalendar)
        assertEquals(0, second.pushed)
        assertEquals(true, settings.slots.first { it.slotKey == "room:1" }.syncedShareOnlyDates)
    }
}
