package io.github.madebymaybe.homestaydiary.sync

import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.BookingEventEntity
import io.github.madebymaybe.homestaydiary.data.DeletedBookingEntity
import io.github.madebymaybe.homestaydiary.data.DeletedBookingEventEntity
import io.github.madebymaybe.homestaydiary.domain.BookingStatus

/** Result of copying pre-v0.3 single-calendar links into the multi-slot tables. */
data class LegacyLinkMigrationPlan(
    val bookingLinks: List<BookingEventEntity> = emptyList(),
    val deletedEvents: List<DeletedBookingEventEntity> = emptyList(),
    val bookingIdsToClear: List<Long> = emptyList(),
    val markerIdsToClear: List<Long> = emptyList()
) {
    val isEmpty: Boolean get() = bookingLinks.isEmpty() && deletedEvents.isEmpty() && bookingIdsToClear.isEmpty() && markerIdsToClear.isEmpty()
}

/**
 * Pure slot rules shared by the sync engine, Settings helpers and tests:
 * which calendars a booking targets, when a booking is pending, which calendars can be picked for
 * a slot, and how legacy single-calendar links are migrated.
 */
object CalendarSlotLogic {

    /**
     * Pseudo-calendar used by a migrated v0.2 tombstone whose event id is unknown ("deleted while
     * disconnected"). Such a row suppresses the booking's footer id in any connected calendar and
     * is never auto-confirmed by absence; it expires through the normal 30-day rule.
     */
    const val LEGACY_UNKNOWN_CALENDAR_ID = -1L
    const val LEGACY_UNKNOWN_EVENT_ID = -1L

    /** True when [slotKey] is not present in any configured slot (a "parked" link). */
    fun isParkedLink(slotKey: String, allSlots: Collection<CalendarSlot>): Boolean =
        allSlots.none { it.slotKey == slotKey }

    /** The connected slot (other than [candidate]'s own key) already using [candidate]'s calendar, if any. */
    fun findCalendarConflict(slots: List<CalendarSlot>, candidate: CalendarSlot): CalendarSlot? {
        if (!candidate.isConnected) return null
        return slots.firstOrNull {
            it.slotKey != candidate.slotKey && it.isConnected && it.calendarId == candidate.calendarId
        }
    }

    /** Active booking → every connected slot it belongs in. Cancelled bookings target nothing. */
    fun targetSlotKeysFor(booking: BookingEntity, connectedSlots: Collection<CalendarSlot>): Set<String> {
        if (booking.status == BookingStatus.CANCELLED) return emptySet()
        val targets = LinkedHashSet<String>()
        for (slot in connectedSlots) {
            if (!slot.isConnected) continue
            when (slot.kind) {
                CalendarSlotKind.SHARED -> targets.add(slot.slotKey)
                CalendarSlotKind.ROOM -> {
                    // A room calendar receives that room's bookings and every whole-villa booking.
                    if (booking.unitId == null || booking.unitId == slot.unitId) targets.add(slot.slotKey)
                }
            }
        }
        return targets
    }

    fun isTargetForSlot(booking: BookingEntity, slot: CalendarSlot): Boolean {
        if (!slot.isConnected || booking.status == BookingStatus.CANCELLED) return false
        return when (slot.kind) {
            CalendarSlotKind.SHARED -> true
            CalendarSlotKind.ROOM -> booking.unitId == null || booking.unitId == slot.unitId
        }
    }

    /**
     * A booking is pending while it is dirty, while any target slot lacks a copy with the current
     * signature, while it has copies in slots that are no longer targets (moved room / cancelled),
     * or, for a cancelled booking, while any old copy still exists.
     *
     * [slots] must be the **full** configured slot list (not only the connected ones): a link whose
     * slot key is not present in any configured slot is "parked" (its slot was disconnected). Parked
     * links are ignored: they are not stale copies to delete, they do not keep a booking pending or
     * dirty, and a cancelled booking with only parked links is not pending. Links to a slot that
     * still exists are stale when they are no longer targets.
     */
    fun pendingBookingIds(
        bookings: Collection<BookingEntity>,
        linksByBooking: Map<Long, List<BookingEventEntity>>,
        slots: Collection<CalendarSlot>
    ): Set<Long> {
        val connectedByKey = slots.filter { it.isConnected }.associateBy { it.slotKey }
        val allKeys = slots.mapTo(HashSet()) { it.slotKey }
        val pending = LinkedHashSet<Long>()
        for (booking in bookings) {
            val links = linksByBooking[booking.id].orEmpty()
            val liveLinks = links.filter { it.slotKey in allKeys }
            if (booking.status == BookingStatus.CANCELLED) {
                if (booking.dirty || liveLinks.isNotEmpty()) pending.add(booking.id)
                continue
            }
            if (booking.dirty) {
                pending.add(booking.id)
                continue
            }
            val targets = targetSlotKeysFor(booking, slots)
            val linksByKey = liveLinks.associateBy { it.slotKey }
            var needsWork = false
            // Copies in slots that are no longer targets (moved room, slot running a different calendar).
            if (liveLinks.any { it.slotKey !in targets }) needsWork = true
            if (!needsWork) {
                val signature = BookingSync.signatureOf(booking)
                for (slotKey in targets) {
                    val link = linksByKey[slotKey]
                    val slot = connectedByKey[slotKey]
                    if (link == null || slot == null || link.calendarId != slot.calendarId || link.syncedSignature != signature) {
                        needsWork = true
                        break
                    }
                }
            }
            if (needsWork) pending.add(booking.id)
        }
        return pending
    }

    /** Writable calendars a slot may pick: everything except calendars already connected to another slot. */
    fun availableCalendarsForSlot(
        writable: List<CalendarInfo>,
        slots: List<CalendarSlot>,
        targetSlotKey: String
    ): List<CalendarInfo> {
        val usedByOtherSlots = slots
            .filter { it.isConnected && it.slotKey != targetSlotKey }
            .map { it.calendarId }
            .toSet()
        return writable.filter { it.id !in usedByOtherSlots }
    }

    /** Calendar name suggested when creating a new local calendar for [slot]. */
    fun suggestedCalendarName(slot: CalendarSlot, unitName: String?): String =
        if (slot.kind == CalendarSlotKind.ROOM) {
            val room = unitName?.trim().orEmpty().ifEmpty { "Room ${slot.unitId ?: ""}".trim() }
            "Homestay Diary \u2014 $room".take(60)
        } else {
            "Homestay Diary"
        }

    /**
     * One-time migration of v0.2 single-calendar links: booking event ids and deletion markers that
     * pointed at the old calendar become rows for the migrated SHARED slot. Markers with a known
     * event id need [sharedCalendarId]; markers **without** an event id (v0.2 "deleted while
     * disconnected" tombstones) are always preserved as an "unknown event" row
     * ([LEGACY_UNKNOWN_CALENDAR_ID] / [LEGACY_UNKNOWN_EVENT_ID]) so their booking ids stay
     * suppressed until an event with the matching footer id is actually deleted or the row expires
     * after 30 days. Markers/rows that already have per-calendar tombstone rows are skipped, so the
     * plan is idempotent even before the legacy columns are cleared.
     */
    fun planLegacyLinkMigration(
        sharedCalendarId: Long?,
        bookings: List<BookingEntity>,
        markers: List<DeletedBookingEntity>,
        existingDeletedEvents: List<DeletedBookingEventEntity> = emptyList()
    ): LegacyLinkMigrationPlan {
        val hasShared = sharedCalendarId != null && sharedCalendarId != -1L
        val bookingLinks = ArrayList<BookingEventEntity>()
        val deletedEvents = ArrayList<DeletedBookingEventEntity>()
        val bookingIdsToClear = ArrayList<Long>()
        val markerIdsToClear = ArrayList<Long>()
        val bookingIdsWithRows = existingDeletedEvents.mapTo(HashSet()) { it.bookingId }

        if (hasShared) {
            for (booking in bookings) {
                val eventId = booking.calendarEventId
                if (eventId != null) {
                    bookingLinks.add(
                        BookingEventEntity(
                            bookingId = booking.id,
                            slotKey = CalendarSlot.SHARED_SLOT_KEY,
                            calendarId = sharedCalendarId!!,
                            eventId = eventId,
                            eventUid = booking.calendarEventUid,
                            syncedSignature = booking.lastSyncedSignature
                        )
                    )
                    bookingIdsToClear.add(booking.id)
                } else if (booking.calendarEventUid != null) {
                    bookingIdsToClear.add(booking.id)
                }
            }
        }
        for (marker in markers) {
            val eventId = marker.calendarEventId
            if (eventId != null) {
                if (!hasShared) continue // keep the legacy marker untouched until a shared calendar exists
                deletedEvents.add(
                    DeletedBookingEventEntity(
                        bookingId = marker.bookingId,
                        calendarId = sharedCalendarId!!,
                        eventId = eventId,
                        eventUid = marker.calendarEventUid,
                        deletedAt = marker.deletedAt
                    )
                )
                markerIdsToClear.add(marker.bookingId)
            } else {
                // v0.2 tombstone without an event id: keep suppressing this booking id.
                if (marker.bookingId !in bookingIdsWithRows) {
                    deletedEvents.add(
                        DeletedBookingEventEntity(
                            bookingId = marker.bookingId,
                            calendarId = LEGACY_UNKNOWN_CALENDAR_ID,
                            eventId = LEGACY_UNKNOWN_EVENT_ID,
                            eventUid = null,
                            deletedAt = marker.deletedAt
                        )
                    )
                }
                if (marker.calendarEventUid != null || marker.calendarId != null) {
                    markerIdsToClear.add(marker.bookingId)
                }
            }
        }
        return LegacyLinkMigrationPlan(bookingLinks, deletedEvents, bookingIdsToClear, markerIdsToClear)
    }
}
