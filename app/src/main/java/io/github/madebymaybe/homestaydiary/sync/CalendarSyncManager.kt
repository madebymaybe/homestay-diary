package io.github.madebymaybe.homestaydiary.sync

import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.DeletedBookingEntity
import io.github.madebymaybe.homestaydiary.domain.BookingSource
import io.github.madebymaybe.homestaydiary.domain.BookingStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class CalendarSyncReport(
    val connected: Boolean,
    val needsReconnect: Boolean = false,
    /** True when the connected calendar could not be read (null cursor); nothing was changed. */
    val readFailed: Boolean = false,
    val pushed: Int = 0,
    val failedPushes: Int = 0,
    val updatedFromCalendar: Int = 0,
    val importedFromCalendar: Int = 0,
    val cancelledFromCalendarDeletion: Int = 0,
    val deletedTombstonedEvents: Int = 0,
    val tombstoneDeleteFailures: Int = 0,
    val deletedDuplicateEvents: Int = 0,
    val prunedTombstones: Int = 0,
    val prunedExpiredTombstones: Int = 0,
    /** Number of missing linked bookings protected by the out-of-sync guard (0 when the guard did not fire). */
    val missingLinkedEvents: Int = 0,
    val warning: String? = null,
    val message: String = ""
)

/** Last sync ended in the out-of-sync warning; [missingCount] bookings can be cancelled via the explicit override. */
data class OutOfSyncWarning(val missingCount: Int, val message: String)

/**
 * Two-way sync between bookings and ONE connected Android calendar.
 *
 * All writes go through [mutex], so UI mutations (which the repository also routes through
 * [runExclusive] / [pushBooking] / [deleteBooking]) can never race a pull. Sync-state writes are
 * additionally compare-and-set on `updatedAt`, so a concurrent edit is re-pushed instead of being
 * marked clean with a stale signature.
 *
 * Deleted bookings leave tombstones; an event whose footer id or event id matches a tombstone is
 * deleted from the calendar and never imported as a new booking.
 */
class CalendarSyncManager(
    private val store: CalendarSyncStore,
    private val gateway: CalendarGateway,
    private val settings: SyncSettingsProvider,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val mutex = Mutex()

    private val _outOfSync = MutableStateFlow<OutOfSyncWarning?>(null)
    /** Non-null when the most recent syncAll() ended in the out-of-sync guard warning. */
    val outOfSync: StateFlow<OutOfSyncWarning?> = _outOfSync.asStateFlow()

    private val reconnectMessage = "The connected calendar could not be verified. Please reconnect it in Settings."

    /** Called after a booking is saved in the DB. Attempts an immediate calendar write if connected. */
    suspend fun pushBooking(bookingId: Long): Boolean = mutex.withLock {
        val connection = settings.calendarConnection()
        if (!connection.isConnected) return@withLock false
        if (!gateway.validateCalendar(connection).valid) return@withLock false
        pushLocked(bookingId, connection)
    }

    /**
     * Deletes a booking safely: the row delete and its tombstone are written in one transaction and
     * the calendar event is removed best-effort. If the event cannot be deleted now, the tombstone
     * keeps blocking the event from being re-imported until a later sync confirms it is gone.
     */
    suspend fun deleteBooking(booking: BookingEntity): Boolean = mutex.withLock {
        val connection = settings.calendarConnection()
        val latest = store.getBooking(booking.id) ?: booking
        val tombstone = DeletedBookingEntity(
            bookingId = latest.id,
            calendarEventId = latest.calendarEventId,
            calendarEventUid = latest.calendarEventUid,
            deletedAt = clock(),
            calendarId = if (connection.isConnected) connection.calendarId else null
        )
        store.deleteBookingWithTombstone(latest.id, tombstone)
        resolveTombstoneNow(tombstone, connection)
    }

    /**
     * Called when the user connects a calendar (including replacing a calendar that failed validation).
     * Existing event links are forgotten and active bookings are queued; when the same calendar is
     * reconnected, [pushLocked] adopts existing events by footer id instead of duplicating them.
     */
    suspend fun connectCalendar(connection: CalendarConnection) = mutex.withLock {
        _outOfSync.value = null
        store.clearBookingCalendarLinks()
        settings.saveCalendarConnection(connection)
    }

    /** Disconnects the calendar and forgets event links, queuing active bookings for the next one. */
    suspend fun resetForDisconnect() = mutex.withLock {
        _outOfSync.value = null
        settings.clearCalendarConnection()
        store.clearBookingCalendarLinks()
    }

    /** Runs [block] while no push, pull or other guarded mutation is in progress (used by backup restore). */
    suspend fun <T> runExclusive(block: suspend () -> T): T = mutex.withLock { block() }

    /** Checks the stored connection against the real calendar row; returns null when it is valid. */
    suspend fun checkConnection(): String? {
        val connection = settings.calendarConnection()
        if (!connection.isConnected) return null
        val validation = gateway.validateCalendar(connection)
        return if (validation.valid) null else (validation.reason ?: reconnectMessage)
    }

    private suspend fun resolveTombstoneNow(tombstone: DeletedBookingEntity, connection: CalendarConnection): Boolean {
        val eventId = tombstone.calendarEventId
        if (eventId == null) {
            if (tombstone.calendarId != null) {
                // The booking was deleted while a calendar was connected and never had an event id here.
                store.deleteTombstone(tombstone.bookingId)
                return true
            }
            // Deleted while disconnected: keep the tombstone so a later reconnect cannot re-import it.
            return true
        }
        if (!connection.isConnected) return false
        if (!gateway.validateCalendar(connection).valid) return false
        val deleted = gateway.deleteEvent(eventId)
        if (deleted) {
            store.deleteTombstone(tombstone.bookingId)
            return true
        }
        return false
    }

    /**
     * @param ignoreMissingGuard explicit user override for the out-of-sync guard: when true, missing
     * linked events are cancelled even if the calendar is empty or many events are missing.
     */
    suspend fun syncAll(ignoreMissingGuard: Boolean = false): CalendarSyncReport = mutex.withLock {
        _outOfSync.value = null
        val connection = settings.calendarConnection()
        // Local maintenance first, so it also runs when no calendar is connected or sync cannot start.
        val expiredPruned = pruneExpiredTombstones(connection.calendarId, clock())
        if (!connection.isConnected) {
            return@withLock CalendarSyncReport(
                connected = false,
                prunedExpiredTombstones = expiredPruned,
                message = "Calendar not connected."
            )
        }
        val validation = gateway.validateCalendar(connection)
        if (!validation.valid) {
            return@withLock CalendarSyncReport(
                connected = false,
                needsReconnect = true,
                prunedExpiredTombstones = expiredPruned,
                message = validation.reason ?: reconnectMessage
            )
        }
        val now = clock()

        // 1. Push every booking that is dirty or still missing an event id.
        var pushed = 0
        var failed = 0
        val pendingIds = store.getPendingForCalendarPush().map { it.id }.distinct()
        for (bookingId in pendingIds) {
            if (store.getBooking(bookingId) == null) continue
            if (pushLocked(bookingId, connection)) pushed++ else failed++
        }

        // 2. Pull. null means the provider could not be read: stop without changing anything.
        val events = gateway.queryEvents(connection.calendarId)
            ?: return@withLock CalendarSyncReport(
                connected = true,
                readFailed = true,
                pushed = pushed,
                failedPushes = failed,
                prunedExpiredTombstones = expiredPruned,
                message = "Could not read the connected calendar. Check calendar permission in Settings."
            )

        val bookings = store.getAllBookings().associateBy { it.id }.toMutableMap()
        val units = store.getUnits()
        val activeUnitNames = units.filter { it.isActive }.map { it.name }
        val tombstones = store.getTombstones().associateBy { it.bookingId }
        val tombstoneByEventId = tombstones.values
            .mapNotNull { tombstone -> tombstone.calendarEventId?.let { it to tombstone } }
            .toMap()

        data class ParsedEvent(val event: CalendarEvent, val parsed: ParsedDescription)

        val parsedEvents = events.map { ParsedEvent(it, BookingSync.parseDescription(it.description)) }

        // A. Events whose footer id OR event id belongs to a deleted booking are never imported.
        val tombstoneForEvent = HashMap<Long, DeletedBookingEntity>()
        val candidateEvents = ArrayList<ParsedEvent>(parsedEvents.size)
        for (entry in parsedEvents) {
            val tombstone = entry.parsed.bookingId?.let { tombstones[it] } ?: tombstoneByEventId[entry.event.eventId]
            if (tombstone != null) {
                tombstoneForEvent[entry.event.eventId] = tombstone
            } else {
                candidateEvents.add(entry)
            }
        }

        // B. Group by footer id to find duplicate events per booking / per unknown footer id.
        val byFooter = LinkedHashMap<Long, MutableList<ParsedEvent>>()
        val noFooter = ArrayList<ParsedEvent>()
        for (entry in candidateEvents) {
            val footerId = entry.parsed.bookingId
            if (footerId != null) byFooter.getOrPut(footerId) { mutableListOf() }.add(entry) else noFooter.add(entry)
        }

        val deleteAsExtra = HashSet<Long>()
        val deleteAsStray = HashSet<Long>()

        for ((footerId, group) in byFooter) {
            val booking = bookings[footerId]
            when {
                booking == null -> {
                    // Unknown footer id: keep the first event for import, delete duplicates.
                    group.drop(1).forEach { deleteAsExtra.add(it.event.eventId) }
                }
                booking.status == BookingStatus.CANCELLED ->
                    group.forEach { deleteAsStray.add(it.event.eventId) }
                else -> {
                    val keeper = group.firstOrNull { it.event.eventId == booking.calendarEventId } ?: group.first()
                    group.forEach { if (it.event.eventId != keeper.event.eventId) deleteAsExtra.add(it.event.eventId) }
                }
            }
        }
        val cancelledEventIds = bookings.values
            .filter { it.status == BookingStatus.CANCELLED }
            .mapNotNull { it.calendarEventId }
            .toSet()
        for (entry in noFooter) {
            if (entry.event.eventId in cancelledEventIds) deleteAsStray.add(entry.event.eventId)
        }

        val eventIds = mutableSetOf<Long>()
        var updated = 0
        var imported = 0
        var deletedTombstoned = 0
        var tombstoneDeleteFailures = 0
        var deletedDuplicates = 0

        // C. Process events in calendar order (DTSTART ascending).
        for (entry in parsedEvents) {
            val event = entry.event
            val parsed = entry.parsed
            val eventId = event.eventId
            val start = event.startEpochDay
            val end = if (event.endEpochDay > start) event.endEpochDay else start + 1

            val tombstone = tombstoneForEvent[eventId]
            if (tombstone != null) {
                if (gateway.deleteEvent(eventId)) {
                    store.deleteTombstone(tombstone.bookingId)
                    deletedTombstoned++
                } else {
                    tombstoneDeleteFailures++
                }
                continue
            }
            if (eventId in deleteAsExtra || eventId in deleteAsStray) {
                if (gateway.deleteEvent(eventId)) deletedDuplicates++
                continue
            }

            val existing = parsed.bookingId?.let { bookings[it] }
                ?: bookings.values.firstOrNull { it.calendarEventId == eventId }

            if (existing != null && existing.status == BookingStatus.CANCELLED) {
                // Stray event pointing at a cancelled booking: delete it, never resurrect.
                if (gateway.deleteEvent(eventId)) deletedDuplicates++
                continue
            }

            eventIds.add(eventId)

            if (existing != null) {
                // A pending local edit must win over the stale calendar copy.
                if (existing.dirty) continue

                val title = BookingSync.parseTitle(event.title, activeUnitNames, event.status)
                val snapshot = SyncSnapshot(
                    guestName = title.guestName,
                    unitId = existing.unitId,
                    checkInEpochDay = start,
                    checkOutEpochDay = end,
                    status = event.status,
                    totalAmount = parsed.totalAmount ?: existing.totalAmount,
                    advanceAmount = parsed.advanceAmount ?: existing.advanceAmount,
                    adults = parsed.adults ?: existing.adults,
                    children = parsed.children ?: existing.children,
                    source = parsed.source ?: existing.source,
                    // Missing human lines keep the existing values instead of blanking them.
                    phone = parsed.phone ?: existing.phone,
                    notes = parsed.notes ?: existing.notes
                ).normalized()
                val signature = snapshot.signature()
                val semanticsChanged = signature != existing.lastSyncedSignature
                val idsChanged = existing.calendarEventId != eventId || existing.calendarEventUid != event.uid
                if (semanticsChanged || idsChanged) {
                    val updatedBooking = existing.copy(
                        guestName = snapshot.guestName,
                        checkInEpochDay = snapshot.checkInEpochDay,
                        checkOutEpochDay = snapshot.checkOutEpochDay,
                        status = snapshot.status,
                        totalAmount = snapshot.totalAmount,
                        advanceAmount = snapshot.advanceAmount,
                        adults = snapshot.adults,
                        children = snapshot.children,
                        source = snapshot.source,
                        phone = snapshot.phone,
                        notes = snapshot.notes,
                        calendarEventId = eventId,
                        calendarEventUid = event.uid,
                        dirty = false,
                        lastSyncedSignature = signature,
                        updatedAt = if (semanticsChanged) now else existing.updatedAt
                    )
                    store.updateBooking(updatedBooking)
                    bookings[updatedBooking.id] = updatedBooking
                    if (semanticsChanged) updated++
                }
                continue
            }

            // D. Unknown event: import as a new booking.
            val title = BookingSync.parseTitle(event.title, activeUnitNames, event.status)
            val suffix = title.unitSuffix
            val isWholeVilla = suffix == null || suffix.equals(BookingSync.WHOLE_VILLA, ignoreCase = true)
            val resolvedUnitId = if (isWholeVilla) {
                null
            } else {
                units.firstOrNull { it.isActive && it.name.trim().equals(suffix, ignoreCase = true) }?.id
            }
            var notes = parsed.notes.orEmpty()
            if (!isWholeVilla && resolvedUnitId == null) {
                val noteLine = "Calendar room \"$suffix\" did not match a room, so it was saved as Whole Villa."
                notes = if (notes.isBlank()) noteLine else "$notes $noteLine"
            }
            val snapshot = SyncSnapshot(
                guestName = title.guestName,
                unitId = resolvedUnitId,
                checkInEpochDay = start,
                checkOutEpochDay = end,
                status = event.status,
                totalAmount = parsed.totalAmount ?: 0L,
                advanceAmount = parsed.advanceAmount ?: 0L,
                adults = parsed.adults ?: 1,
                children = parsed.children ?: 0,
                // Events not created by Homestay Diary always arrive with source "Other".
                source = BookingSource.OTHER,
                phone = parsed.phone ?: "",
                notes = notes
            ).normalized()
            val newBooking = BookingEntity(
                unitId = snapshot.unitId,
                guestName = snapshot.guestName,
                phone = snapshot.phone,
                checkInEpochDay = snapshot.checkInEpochDay,
                checkOutEpochDay = snapshot.checkOutEpochDay,
                adults = snapshot.adults,
                children = snapshot.children,
                totalAmount = snapshot.totalAmount,
                advanceAmount = snapshot.advanceAmount,
                source = snapshot.source,
                status = snapshot.status,
                notes = snapshot.notes,
                calendarEventId = eventId,
                calendarEventUid = event.uid,
                createdAt = now,
                updatedAt = now,
                dirty = false,
                lastSyncedSignature = snapshot.signature()
            )
            val newId = store.insertBooking(newBooking)
            // Belt and braces: an automatically assigned id must never stay suppressed by an old tombstone.
            if (store.getTombstone(newId) != null) store.deleteTombstone(newId)
            bookings[newId] = newBooking.copy(id = newId)
            imported++
        }

        // E. Prune tombstones whose event is confirmed gone from this same calendar.
        var prunedTombstones = 0
        val matchedTombstoneIds = tombstoneForEvent.values.map { it.bookingId }.toSet()
        for (tombstone in store.getTombstones()) {
            if (tombstone.bookingId in matchedTombstoneIds) continue // event still existed; delete succeeded (already pruned) or failed (keep)
            if (tombstone.calendarId != null && tombstone.calendarId == connection.calendarId) {
                store.deleteTombstone(tombstone.bookingId)
                prunedTombstones++
            }
        }

        // F. Calendar-side deletions, with a guard against a momentarily empty or partial calendar.
        val linked = bookings.values.filter {
            it.status != BookingStatus.CANCELLED && it.calendarEventId != null && !it.dirty
        }
        val missing = linked.filter { it.calendarEventId !in eventIds }
        var warning: String? = null
        var missingLinked = 0
        var cancelled = 0
        if (missing.isNotEmpty()) {
            val emptyCalendarSuspicion = linked.isNotEmpty() && eventIds.isEmpty()
            val massMissingSuspicion = missing.size > 1 && missing.size * 4 > linked.size
            if ((emptyCalendarSuspicion || massMissingSuspicion) && !ignoreMissingGuard) {
                warning = OUT_OF_SYNC_WARNING
                missingLinked = missing.size
                _outOfSync.value = OutOfSyncWarning(missingCount = missingLinked, message = OUT_OF_SYNC_WARNING)
            } else {
                for (booking in missing) {
                    val cancelledBooking = booking.copy(
                        status = BookingStatus.CANCELLED,
                        calendarEventId = null,
                        calendarEventUid = null,
                        dirty = false
                    )
                    val signature = BookingSync.snapshotOf(cancelledBooking).signature()
                    if (store.markCancelledFromCalendarCas(booking.id, booking.updatedAt, now, signature)) {
                        bookings[booking.id] = cancelledBooking.copy(
                            updatedAt = now,
                            lastSyncedSignature = signature
                        )
                        cancelled++
                    }
                }
            }
        }

        val details = buildList {
            if (pushed > 0) add("pushed $pushed")
            if (updated > 0) add("updated $updated from calendar")
            if (imported > 0) add("imported $imported new")
            if (cancelled > 0) add("cancelled $cancelled")
            if (deletedTombstoned > 0) add("removed $deletedTombstoned deleted event(s)")
            if (tombstoneDeleteFailures > 0) add("could not remove $tombstoneDeleteFailures deleted event(s) yet")
            if (deletedDuplicates > 0) add("removed $deletedDuplicates duplicate event(s)")
            if (prunedTombstones > 0) add("cleared $prunedTombstones pending deletion(s)")
            if (expiredPruned > 0) add("forgot $expiredPruned old deletion(s)")
            if (failed > 0) add("$failed failed to push")
        }
        val summary = if (details.isEmpty()) "Calendar synced. Everything is up to date." else "Calendar synced: ${details.joinToString(", ")}."
        val message = if (warning != null) {
            if (failed > 0) "$warning ($failed booking(s) could not be pushed.)" else warning
        } else {
            settings.setLastSyncAt(now)
            summary
        }

        return CalendarSyncReport(
            connected = true,
            pushed = pushed,
            failedPushes = failed,
            updatedFromCalendar = updated,
            importedFromCalendar = imported,
            cancelledFromCalendarDeletion = cancelled,
            deletedTombstonedEvents = deletedTombstoned,
            tombstoneDeleteFailures = tombstoneDeleteFailures,
            deletedDuplicateEvents = deletedDuplicates,
            prunedTombstones = prunedTombstones,
            prunedExpiredTombstones = expiredPruned,
            missingLinkedEvents = missingLinked,
            warning = warning,
            message = message
        )
    }

    /**
     * Forgets local tombstones older than [TOMBSTONE_MAX_AGE_MS] that do not belong to the currently
     * connected calendar. Tombstones for the connected calendar are never aged out here because the
     * event may still exist there and has not been confirmed deleted yet.
     */
    private suspend fun pruneExpiredTombstones(connectedCalendarId: Long, now: Long): Int {
        val cutoff = now - TOMBSTONE_MAX_AGE_MS
        var pruned = 0
        for (tombstone in store.getTombstones()) {
            if (tombstone.deletedAt >= cutoff) continue
            if (tombstone.calendarId == connectedCalendarId) continue
            store.deleteTombstone(tombstone.bookingId)
            pruned++
        }
        return pruned
    }

    /**
     * Pushes the current revision of one booking. The sync-state write is CAS on `updatedAt`: if the
     * booking changed while the slow calendar write was in flight, the newer revision is pushed again.
     */
    private suspend fun pushLocked(bookingId: Long, connection: CalendarConnection): Boolean {
        var attempts = 0
        while (attempts < MAX_PUSH_ATTEMPTS) {
            attempts++
            val booking = store.getBooking(bookingId) ?: return false
            val signature = BookingSync.signatureOf(booking)

            if (booking.status == BookingStatus.CANCELLED) {
                val eventId = booking.calendarEventId
                if (eventId != null && !gateway.deleteEvent(eventId)) return false
                val cas = store.updateSyncStateCas(booking.id, booking.updatedAt, null, null, signature)
                if (cas) return true
                continue // changed while deleting: re-read and handle the new revision
            }

            // After a disconnect (or on a reconnected calendar) an event may already exist without us
            // knowing its id. Adopt it by footer id so syncing never duplicates events.
            val eventBooking = if (booking.calendarEventId == null) {
                val existing = gateway.findEventByBookingId(connection.calendarId, booking.id)
                if (existing != null) {
                    booking.copy(calendarEventId = existing.eventId, calendarEventUid = existing.eventUid)
                } else {
                    booking
                }
            } else {
                booking
            }

            val unitName = eventBooking.unitId?.let { store.getUnit(it)?.name }
            val ref = gateway.upsertEvent(connection.calendarId, eventBooking, unitName) ?: return false
            val cas = store.updateSyncStateCas(booking.id, booking.updatedAt, ref.eventId, ref.eventUid, signature)
            if (cas) return true
            // Else: a newer revision exists in the DB; loop and push it as well.
        }
        return false
    }

    companion object {
        const val MAX_PUSH_ATTEMPTS = 4
        const val TOMBSTONE_MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
        const val OUT_OF_SYNC_WARNING =
            "Calendar looks out of sync — no bookings were cancelled. Sync again to check, or accept these deletions only if you really deleted them in your calendar."
    }
}
