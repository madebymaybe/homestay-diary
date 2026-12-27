package io.github.madebymaybe.homestaydiary.sync

import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.BookingEventEntity
import io.github.madebymaybe.homestaydiary.data.DeletedBookingEntity
import io.github.madebymaybe.homestaydiary.data.DeletedBookingEventEntity
import io.github.madebymaybe.homestaydiary.domain.BookingSource
import io.github.madebymaybe.homestaydiary.domain.BookingStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class CalendarSyncReport(
    /** True when at least one calendar slot is connected. */
    val connected: Boolean,
    val needsReconnect: Boolean = false,
    val needsReconnectSlots: List<String> = emptyList(),
    /** True when at least one valid connected calendar could not be read (null cursor). */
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
    /** Number of missing linked bookings protected by the out-of-sync guard across all slots. */
    val missingLinkedEvents: Int = 0,
    val warning: String? = null,
    val message: String = ""
)

/**
 * Last sync ended in the out-of-sync warning; [missingCount] bookings can be cancelled via the
 * explicit override. [slotKeys] are the slots whose guard warned, so accepting the deletions only
 * overrides the guard for those calendars.
 */
data class OutOfSyncWarning(
    val missingCount: Int,
    val message: String,
    val slotKeys: Set<String> = emptySet()
)

/** Result of [CalendarSyncManager.connectSlot]: a calendar already used by another slot is rejected. */
data class SlotConnectionResult(val ok: Boolean, val error: String? = null)

/**
 * Multi-slot two-way sync between bookings and the calendars connected in Settings:
 * one optional SHARED calendar (every booking) and one calendar per room.
 *
 * All writes go through [mutex]. Each calendar has its own link row per booking
 * (`booking_events`), so a booking can be synced to several calendars independently, moved between
 * rooms, and edited externally in any of them. Deleted bookings leave per-calendar tombstones
 * (`deleted_booking_events`) plus a marker in `deleted_bookings`.
 */
class CalendarSyncManager(
    private val store: CalendarSyncStore,
    private val gateway: CalendarGateway,
    private val settings: SyncSettingsProvider,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val mutex = Mutex()
    private var legacyMigrationDone = false

    private val _outOfSync = MutableStateFlow<OutOfSyncWarning?>(null)
    /** Non-null when the most recent syncAll() ended in the out-of-sync guard warning. */
    val outOfSync: StateFlow<OutOfSyncWarning?> = _outOfSync.asStateFlow()

    private val reconnectMessage = "The connected calendar could not be verified. Please reconnect it in Settings."

    private data class SlotValidation(
        val validSlots: List<CalendarSlot>,
        val invalidReasons: Map<String, String>
    )

    private enum class PushOutcome { DONE, INCOMPLETE_INVALID, FAILED, NOT_FOUND }

    private class SyncStats {
        var pushedWrites: Int = 0
        var updated: Int = 0
        var imported: Int = 0
        var cancelled: Int = 0
        var deletedTombstoned: Int = 0
        var tombstoneDeleteFailures: Int = 0
        var deletedDuplicates: Int = 0
        var prunedMarkers: Int = 0
        var readFailed: Boolean = false
        var staleCleanupFailures: Int = 0
        val failedBookingIds: HashSet<Long> = HashSet()
        /** Bookings whose footer-matched tombstone event was deleted while a legacy unknown row existed. */
        val legacyDeletedBookingIds: HashSet<Long> = HashSet()
    }

    private data class PullResult(val warningFired: Boolean, val missingCount: Int)

    // ---------------------------------------------------------------- lifecycle / slots

    /**
     * One-time copy of legacy v0.2 single-calendar links into the per-slot tables. Runs under the
     * sync lock and is idempotent (the legacy columns are cleared after copying).
     */
    suspend fun ensureLegacyMigration() = mutex.withLock { ensureLegacyMigratedLocked() }

    private suspend fun ensureLegacyMigratedLocked() {
        if (legacyMigrationDone) return
        val shared = settings.calendarSlots().firstOrNull { it.kind == CalendarSlotKind.SHARED && it.isConnected }
        val plan = CalendarSlotLogic.planLegacyLinkMigration(
            sharedCalendarId = shared?.calendarId,
            bookings = store.getAllBookings(),
            markers = store.getTombstones(),
            existingDeletedEvents = store.getDeletedBookingEvents()
        )
        if (shared == null) {
            // Without a connected shared slot the single-calendar links cannot be migrated yet. Do not
            // mark the migration done; keep legacy markers alive, but preserve v0.2 markers that had
            // no event id ("deleted while disconnected") right away as unknown-event rows.
            if (!plan.isEmpty) store.applyLegacyLinkMigration(plan)
            return
        }
        store.applyLegacyLinkMigration(plan)
        legacyMigrationDone = true
    }

    /**
     * Connects/replaces one slot. Links are kept: for the same calendar they are adopted (updated in
     * place), for a different calendar the old link is replaced without touching the old calendar.
     * A calendar already connected to another slot is rejected instead of silently reassigning it.
     */
    suspend fun connectSlot(slot: CalendarSlot): SlotConnectionResult = mutex.withLock {
        // Reconnecting a calendar that used "Share only dates" before keeps that privacy mode even
        // when the caller passes a fresh default slot (for example after Disconnect).
        val remembered = if (slot.isConnected) settings.rememberedShareOnlyDates(slot.calendarId) else null
        val effectiveSlot = if (remembered != null) slot.copy(shareOnlyDates = remembered) else slot
        val conflict = CalendarSlotLogic.findCalendarConflict(settings.calendarSlots(), effectiveSlot)
        if (conflict != null) {
            val where = if (conflict.kind == CalendarSlotKind.SHARED) {
                "the shared calendar"
            } else {
                "the ${store.getUnit(conflict.unitId ?: -1L)?.name ?: "Room"} calendar"
            }
            return@withLock SlotConnectionResult(
                ok = false,
                error = "That calendar is already connected to $where. Disconnect it there first, or pick a different calendar."
            )
        }
        _outOfSync.value = null
        settings.saveCalendarSlot(effectiveSlot)
        if (effectiveSlot.isConnected) {
            settings.rememberShareOnlyDates(effectiveSlot.calendarId, effectiveSlot.shareOnlyDates)
        }
        SlotConnectionResult(ok = true)
    }

    /**
     * Removes a slot from settings only. Its event links are kept as "parked" links: they are
     * ignored while the slot is gone, keep their calendar's deletion tombstones alive, and let a
     * later reconnect of the same calendar adopt existing events instead of duplicating them.
     * Events in the removed calendar are not deleted.
     */
    suspend fun removeSlot(slotKey: String) = mutex.withLock {
        _outOfSync.value = null
        settings.removeCalendarSlot(slotKey)
    }

    /**
     * Turns the "Share only dates" privacy mode of a connected slot on or off. Every link of the
     * slot is marked stale (syncedSignature = null) so the next push rewrites its events in the new
     * content mode; other slots are untouched. Returns false when the slot is not connected.
     */
    suspend fun setSlotPrivacy(slotKey: String, enabled: Boolean): Boolean = mutex.withLock {
        val slot = settings.calendarSlots().firstOrNull { it.slotKey == slotKey } ?: return@withLock false
        if (!slot.isConnected) return@withLock false
        if (slot.shareOnlyDates != enabled) {
            settings.saveCalendarSlot(slot.copy(shareOnlyDates = enabled))
            settings.rememberShareOnlyDates(slot.calendarId, enabled)
            store.clearSignaturesForSlot(slotKey)
        }
        true
    }

    /**
     * Detects a privacy-mode change out-of-band (restored preference, edited slot, crash before a
     * sync finished) using the persisted [CalendarSlot.syncedShareOnlyDates] marker. When the slot's
     * current mode differs from what its links were last synced with, its links are marked stale so
     * the pending push rewrites that calendar in the right content mode.
     */
    private suspend fun reconcilePrivacyModesLocked() {
        for (slot in settings.calendarSlots()) {
            if (!slot.isConnected) continue
            val synced = slot.syncedShareOnlyDates ?: continue
            if (synced != slot.shareOnlyDates) {
                store.clearSignaturesForSlot(slot.slotKey)
            }
        }
    }

    /** Records that a valid slot's links have been reconciled/pushed for its current privacy mode. */
    private fun markSlotsSynced(slots: Collection<CalendarSlot>) {
        for (slot in slots) {
            if (slot.syncedShareOnlyDates != slot.shareOnlyDates) {
                settings.markSlotShareOnlyDatesSynced(slot.slotKey, slot.shareOnlyDates)
            }
        }
    }

    /** Runs [block] while no push, pull or other guarded mutation is in progress (used by backup restore). */
    suspend fun <T> runExclusive(block: suspend () -> T): T = mutex.withLock { block() }

    /** Validates every connected slot; returns slotKey -> plain-language reason for invalid ones. */
    suspend fun checkSlotConnections(): Map<String, String> = mutex.withLock {
        val connected = settings.calendarSlots().filter { it.isConnected }
        validateSlots(connected).invalidReasons
    }

    private suspend fun validateSlots(slots: List<CalendarSlot>): SlotValidation {
        val valid = ArrayList<CalendarSlot>(slots.size)
        val invalid = LinkedHashMap<String, String>()
        for (slot in slots) {
            val validation = gateway.validateCalendar(slot.toConnection())
            if (validation.valid) {
                valid.add(slot)
            } else {
                invalid[slot.slotKey] = validation.reason ?: reconnectMessage
            }
        }
        return SlotValidation(valid, invalid)
    }

    // ------------------------------------------------------------------ delete booking

    /**
     * Deletes a booking with per-calendar tombstones: row, its links and the per-calendar event
     * tombstones are written in one transaction. Events are then deleted best-effort; failed or
     * unreachable ones stay tombstoned until a valid connected slot confirms them deleted.
     */
    suspend fun deleteBooking(booking: BookingEntity): Boolean = mutex.withLock {
        ensureLegacyMigratedLocked()
        val now = clock()
        val latest = store.getBooking(booking.id) ?: booking
        val links = store.getBookingEventsForBooking(latest.id)
        if (links.isEmpty()) {
            // No calendar copy exists (or the slot was disconnected): no tombstones are left behind.
            store.deleteBookingWithTombstones(latest.id, emptyList(), null)
            return@withLock true
        }
        val deletedEvents = links.map {
            DeletedBookingEventEntity(
                bookingId = latest.id,
                calendarId = it.calendarId,
                eventId = it.eventId,
                eventUid = it.eventUid,
                deletedAt = now
            )
        }
        val marker = DeletedBookingEntity(
            bookingId = latest.id,
            calendarEventId = null,
            calendarEventUid = null,
            deletedAt = now,
            calendarId = null
        )
        store.deleteBookingWithTombstones(latest.id, deletedEvents, marker)

        val connectedByCalendarId = settings.calendarSlots()
            .filter { it.isConnected }
            .associateBy { it.calendarId }
        var allDeleted = true
        for (row in deletedEvents) {
            val slot = connectedByCalendarId[row.calendarId]
            val canTouch = slot != null && gateway.validateCalendar(slot.toConnection()).valid
            if (canTouch && gateway.deleteEvent(row.eventId)) {
                store.deleteDeletedBookingEvent(row.bookingId, row.calendarId)
            } else {
                allDeleted = false
            }
        }
        pruneMarkerIfNoEventsLeft(latest.id, SyncStats())
        allDeleted
    }

    // --------------------------------------------------------------------- pushBooking

    /** Called after a booking is saved in the DB. Pushes that booking to its valid target slots. */
    suspend fun pushBooking(bookingId: Long): Boolean = mutex.withLock {
        ensureLegacyMigratedLocked()
        reconcilePrivacyModesLocked()
        val allSlots = settings.calendarSlots()
        val connected = allSlots.filter { it.isConnected }
        if (connected.isEmpty()) return@withLock false
        val validation = validateSlots(connected)
        val stats = SyncStats()
        val outcome = pushOneBooking(
            bookingId = bookingId,
            allSlots = allSlots,
            connectedSlots = connected,
            validKeys = validation.validSlots.map { it.slotKey }.toSet(),
            invalidKeys = validation.invalidReasons.keys,
            stats = stats
        )
        if (outcome == PushOutcome.DONE) markSlotsSynced(validation.validSlots)
        outcome == PushOutcome.DONE
    }

    // ------------------------------------------------------------------------ syncAll

    /**
     * @param ignoreMissingGuard explicit user override for the out-of-sync guard for every slot:
     * when true, missing linked events are cancelled even if a slot's calendar is empty or many
     * events are missing.
     * @param overrideSlotKeys per-slot override (used by "Accept these deletions"): the guard is
     * bypassed only for these slot keys, other slots keep their protection.
     */
    suspend fun syncAll(
        ignoreMissingGuard: Boolean = false,
        overrideSlotKeys: Set<String> = emptySet()
    ): CalendarSyncReport = mutex.withLock {
        _outOfSync.value = null
        ensureLegacyMigratedLocked()
        reconcilePrivacyModesLocked()
        val now = clock()
        val allSlots = settings.calendarSlots()
        val connectedSlots = allSlots.filter { it.isConnected }
        val connectedCalendarIds = connectedSlots.map { it.calendarId }.toSet()
        val expiredPruned = cleanupExpiredTombstoneEvents(now, connectedCalendarIds)

        if (connectedSlots.isEmpty()) {
            val prunedMarkers = store.pruneTombstoneMarkersWithoutEvents()
            return@withLock CalendarSyncReport(
                connected = false,
                prunedTombstones = prunedMarkers,
                prunedExpiredTombstones = expiredPruned,
                message = "No calendars connected."
            )
        }

        val validation = validateSlots(connectedSlots)
        val validSlots = validation.validSlots
        val validKeys = validSlots.map { it.slotKey }.toSet()
        val invalidKeys = validation.invalidReasons.keys
        val stats = SyncStats()

        // Phase 1: push pending bookings to every valid target slot; clean stale copies.
        pushPhase(allSlots, connectedSlots, validKeys, invalidKeys, stats)

        // Phase 2: pull each valid slot independently (an unreadable slot is skipped entirely).
        var warningFired = false
        var missingLinkedTotal = 0
        val warningSlotKeys = LinkedHashSet<String>()
        for (slot in validSlots) {
            val overrideGuard = ignoreMissingGuard || slot.slotKey in overrideSlotKeys
            val result = pullSlot(slot, now, overrideGuard, stats)
            if (result.warningFired) {
                warningFired = true
                missingLinkedTotal += result.missingCount
                warningSlotKeys.add(slot.slotKey)
            }
        }

        // Legacy "deleted while disconnected" rows have no per-calendar event to observe. Once an
        // event matching the footer id was actually deleted in a valid slot, remove the row — but
        // only when every connected slot was healthy in this run, so a copy in an invalid or
        // unreadable calendar can never be re-imported on reconnect.
        if (!stats.readFailed && invalidKeys.isEmpty() && stats.legacyDeletedBookingIds.isNotEmpty()) {
            for (bookingId in stats.legacyDeletedBookingIds) {
                val rows = store.getDeletedBookingEventsForBooking(bookingId)
                for (row in rows) {
                    if (row.calendarId == CalendarSlotLogic.LEGACY_UNKNOWN_CALENDAR_ID) {
                        store.deleteDeletedBookingEvent(row.bookingId, row.calendarId)
                    }
                }
                pruneMarkerIfNoEventsLeft(bookingId, stats)
            }
        }

        // Phase 3: propagate external edits, new imports and calendar-side cancellations to all
        // copies. Skipped when the pull changed nothing, so an already-rewritten dirty booking (for
        // example a renamed room while one slot needs reconnecting) is not written twice per sync.
        if (validSlots.isNotEmpty() && (stats.updated > 0 || stats.imported > 0 || stats.cancelled > 0)) {
            pushPhase(allSlots, connectedSlots, validKeys, invalidKeys, stats)
        }

        // Valid slots have now been reconciled with their current privacy mode (all stale links
        // were either rewritten in phase 1/3 or are still pending because the push failed).
        markSlotsSynced(validSlots)

        stats.prunedMarkers += store.pruneTombstoneMarkersWithoutEvents()

        var warning: String? = null
        if (warningFired) {
            warning = OUT_OF_SYNC_WARNING
            _outOfSync.value = OutOfSyncWarning(
                missingCount = missingLinkedTotal,
                message = OUT_OF_SYNC_WARNING,
                slotKeys = warningSlotKeys
            )
        }
        val needsReconnect = validation.invalidReasons.isNotEmpty()

        val details = buildList {
            if (stats.pushedWrites > 0) add("pushed ${stats.pushedWrites}")
            if (stats.updated > 0) add("updated ${stats.updated} from calendar")
            if (stats.imported > 0) add("imported ${stats.imported} new")
            if (stats.cancelled > 0) add("cancelled ${stats.cancelled}")
            if (stats.deletedTombstoned > 0) add("removed ${stats.deletedTombstoned} deleted event(s)")
            if (stats.tombstoneDeleteFailures > 0) add("could not remove ${stats.tombstoneDeleteFailures} deleted event(s) yet")
            if (stats.deletedDuplicates > 0) add("removed ${stats.deletedDuplicates} duplicate event(s)")
            if (stats.prunedMarkers > 0) add("cleared ${stats.prunedMarkers} pending deletion(s)")
            if (expiredPruned > 0) add("forgot $expiredPruned old deletion(s)")
            if (stats.staleCleanupFailures > 0) add("could not remove ${stats.staleCleanupFailures} stale cop${if (stats.staleCleanupFailures == 1) "y" else "ies"}")
            if (stats.failedBookingIds.isNotEmpty()) add("${stats.failedBookingIds.size} failed to push")
        }
        val summary = when {
            details.isNotEmpty() -> "Calendar synced: ${details.joinToString(", ")}."
            validSlots.isEmpty() -> "No calendars could be synced."
            else -> "Calendar synced. Everything is up to date."
        }
        val message = buildString {
            if (warning != null) append(warning) else append(summary)
            if (needsReconnect) {
                if (isNotEmpty()) append(' ')
                append("${validation.invalidReasons.size} connected calendar${if (validation.invalidReasons.size == 1) "" else "s"} need reconnecting in Settings.")
            }
        }

        val clean = !needsReconnect &&
            !stats.readFailed &&
            !warningFired &&
            stats.failedBookingIds.isEmpty() &&
            stats.staleCleanupFailures == 0 &&
            stats.tombstoneDeleteFailures == 0
        if (clean) settings.setLastSyncAt(now)

        return@withLock CalendarSyncReport(
            connected = true,
            needsReconnect = needsReconnect,
            needsReconnectSlots = validation.invalidReasons.keys.toList(),
            readFailed = stats.readFailed,
            pushed = stats.pushedWrites,
            failedPushes = stats.failedBookingIds.size,
            updatedFromCalendar = stats.updated,
            importedFromCalendar = stats.imported,
            cancelledFromCalendarDeletion = stats.cancelled,
            deletedTombstonedEvents = stats.deletedTombstoned,
            tombstoneDeleteFailures = stats.tombstoneDeleteFailures,
            deletedDuplicateEvents = stats.deletedDuplicates,
            prunedTombstones = stats.prunedMarkers,
            prunedExpiredTombstones = expiredPruned,
            missingLinkedEvents = missingLinkedTotal,
            warning = warning,
            message = message
        )
    }

    // ------------------------------------------------------------------ tombstone helpers

    /**
     * Forgets per-calendar tombstone rows older than [TOMBSTONE_MAX_AGE_MS] whose calendar is not
     * one of the connected slots. Rows for connected calendars are never aged out until their event
     * is confirmed deleted; markers without any rows are pruned.
     */
    private suspend fun cleanupExpiredTombstoneEvents(now: Long, connectedCalendarIds: Set<Long>): Int {
        val cutoff = now - TOMBSTONE_MAX_AGE_MS
        return store.expireDeletedBookingEvents(cutoff, connectedCalendarIds)
    }

    private suspend fun pruneMarkerIfNoEventsLeft(bookingId: Long, stats: SyncStats) {
        if (store.getTombstone(bookingId) == null) return
        if (store.getDeletedBookingEventsForBooking(bookingId).isEmpty()) {
            store.deleteTombstone(bookingId)
            stats.prunedMarkers++
        }
    }

    // ----------------------------------------------------------------------- push phase

    private suspend fun pushPhase(
        allSlots: List<CalendarSlot>,
        connectedSlots: List<CalendarSlot>,
        validKeys: Set<String>,
        invalidKeys: Set<String>,
        stats: SyncStats
    ) {
        val bookings = store.getAllBookings()
        val linksByBooking = store.getAllBookingEvents().groupBy { it.bookingId }
        val pendingIds = CalendarSlotLogic.pendingBookingIds(bookings, linksByBooking, allSlots)
        for (bookingId in pendingIds) {
            when (pushOneBooking(bookingId, allSlots, connectedSlots, validKeys, invalidKeys, stats)) {
                PushOutcome.FAILED -> stats.failedBookingIds.add(bookingId)
                else -> Unit
            }
        }
    }

    /**
     * Pushes the current revision of one booking to every valid target slot, removes copies that
     * are no longer targets (moved room / cancelled), and clears dirty via compare-and-set on
     * `updatedAt`. Links whose slot key is not configured at all are parked and ignored.
     *
     * A clean booking whose copy already carries the current signature is never rewritten. A dirty
     * booking rewrites every target copy once (needed for room renames, where event titles change
     * even though the booking signature is unchanged).
     */
    private suspend fun pushOneBooking(
        bookingId: Long,
        allSlots: List<CalendarSlot>,
        connectedSlots: List<CalendarSlot>,
        validKeys: Set<String>,
        invalidKeys: Set<String>,
        stats: SyncStats
    ): PushOutcome {
        val allSlotKeys = allSlots.mapTo(HashSet()) { it.slotKey }
        val connectedByKey = connectedSlots.associateBy { it.slotKey }
        var attempts = 0
        while (attempts < MAX_PUSH_ATTEMPTS) {
            attempts++
            val booking = store.getBooking(bookingId) ?: return PushOutcome.NOT_FOUND
            val signature = BookingSync.signatureOf(booking)
            val links = store.getBookingEventsForBooking(bookingId).associateBy { it.slotKey }
            var failed = false
            var incompleteInvalid = false

            if (booking.status == BookingStatus.CANCELLED) {
                for ((slotKey, link) in links) {
                    if (slotKey !in allSlotKeys) continue // parked link: ignored while its slot is gone
                    val slot = connectedByKey[slotKey]
                    if (slot == null) {
                        // Slot exists but is not connected: forget the local link only.
                        store.deleteBookingEvent(bookingId, slotKey)
                        continue
                    }
                    if (link.calendarId != slot.calendarId) {
                        // The slot now runs another calendar; the old copy is not reachable (left behind).
                        store.deleteBookingEvent(bookingId, slotKey)
                        continue
                    }
                    if (slotKey in invalidKeys) {
                        // Keep the link so the event can be removed once the slot is valid again.
                        incompleteInvalid = true
                        continue
                    }
                    if (!gateway.deleteEvent(link.eventId)) {
                        failed = true
                        continue
                    }
                    store.deleteBookingEvent(bookingId, slotKey)
                }
                if (failed) return PushOutcome.FAILED
                if (incompleteInvalid) return PushOutcome.INCOMPLETE_INVALID
                val cas = store.clearDirtyCas(bookingId, booking.updatedAt, signature)
                if (cas) return PushOutcome.DONE
                continue // changed while pushing: re-read and handle the new revision
            }

            val targets = CalendarSlotLogic.targetSlotKeysFor(booking, connectedSlots)

            // Copies in slots that still exist but are no longer targets (moved room).
            for ((slotKey, link) in links) {
                if (slotKey !in allSlotKeys) continue // parked link: not a stale copy
                if (slotKey in targets) continue
                val slot = connectedByKey[slotKey]
                if (slot == null) {
                    store.deleteBookingEvent(bookingId, slotKey)
                    continue
                }
                if (link.calendarId != slot.calendarId) {
                    // Slot was connected to a different calendar: drop the old local link without
                    // deleting from the old calendar (same as after a disconnect).
                    store.deleteBookingEvent(bookingId, slotKey)
                    continue
                }
                if (slotKey in invalidKeys) {
                    incompleteInvalid = true
                    continue
                }
                if (!gateway.deleteEvent(link.eventId)) {
                    failed = true
                    stats.staleCleanupFailures++
                    continue
                }
                store.deleteBookingEvent(bookingId, slotKey)
            }

            // Target copies.
            val unitName = booking.unitId?.let { store.getUnit(it)?.name }
            for (slotKey in targets) {
                val slot = connectedByKey[slotKey] ?: continue
                val link = links[slotKey]
                if (!booking.dirty && link != null && link.calendarId == slot.calendarId &&
                    link.syncedSignature == signature
                ) {
                    continue // clean and already current: no redundant calendar write
                }
                if (slotKey !in validKeys) {
                    incompleteInvalid = true
                    continue
                }
                val existingEventId: Long? = if (link != null && link.calendarId == slot.calendarId) {
                    link.eventId
                } else {
                    gateway.findEventByBookingId(slot.calendarId, bookingId)?.eventId
                }
                val ref = gateway.upsertEvent(
                    calendarId = slot.calendarId,
                    booking = booking,
                    unitName = unitName,
                    existingEventId = existingEventId,
                    shareOnlyDates = slot.shareOnlyDates
                )
                if (ref == null) {
                    failed = true
                    continue
                }
                store.upsertBookingEvent(
                    BookingEventEntity(
                        bookingId = bookingId,
                        slotKey = slotKey,
                        calendarId = slot.calendarId,
                        eventId = ref.eventId,
                        eventUid = ref.eventUid,
                        syncedSignature = signature
                    )
                )
                stats.pushedWrites++
            }

            if (failed) return PushOutcome.FAILED
            if (incompleteInvalid) return PushOutcome.INCOMPLETE_INVALID
            val cas = store.clearDirtyCas(bookingId, booking.updatedAt, signature)
            if (cas) return PushOutcome.DONE
            // A newer revision exists: loop and push it as well.
        }
        return PushOutcome.FAILED
    }

    // ----------------------------------------------------------------------- pull phase

    private data class ParsedEvent(val event: CalendarEvent, val parsed: ParsedDescription)

    /**
     * Pulls one valid connected slot. Returns whether the out-of-sync guard fired for this slot.
     * A null queryEvents result skips the whole slot: no cancellations, duplicate cleanup or
     * tombstone cleanup happen for an unreadable calendar.
     */
    private suspend fun pullSlot(
        slot: CalendarSlot,
        now: Long,
        overrideMissingGuard: Boolean,
        stats: SyncStats
    ): PullResult {
        val events = gateway.queryEvents(slot.calendarId)
        if (events == null) {
            stats.readFailed = true
            return PullResult(false, 0)
        }

        val bookings = store.getAllBookings().associateBy { it.id }.toMutableMap()
        val units = store.getUnits()
        val activeUnitNames = units.filter { it.isActive }.map { it.name }
        val slotLinkList = store.getBookingEventsForSlot(slot.slotKey)
        val slotLinks = slotLinkList.associateBy { it.bookingId }
        val linksByEventId = slotLinks.values.associateBy { it.eventId }
        val markers = store.getTombstones().associateBy { it.bookingId }

        val presentEventIds = events.mapTo(HashSet()) { it.eventId }

        // Per-calendar tombstone rows whose event is still present keep their event matched as a
        // tombstone. Rows whose event is absent can only be confirmed gone when the read is
        // trustworthy: a zero-event read while this calendar still has pending tombstone rows is
        // skipped entirely, and a partial read never confirms more than a small minority of rows.
        val deletedRows = store.getDeletedBookingEventsForCalendar(slot.calendarId)
        val deletedRowsByEventId = HashMap<Long, DeletedBookingEventEntity>()
        val absentRows = ArrayList<DeletedBookingEventEntity>()
        for (row in deletedRows) {
            if (row.eventId in presentEventIds) {
                deletedRowsByEventId[row.eventId] = row
            } else {
                absentRows.add(row)
            }
        }
        if (absentRows.isNotEmpty()) {
            val linkedInSlot = slotLinkList.count { it.slotKey == slot.slotKey && it.calendarId == slot.calendarId }
            val zeroEventsSuspicion = events.isEmpty()
            val partialReadSuspicion = absentRows.size > 1 && absentRows.size * 4 > (linkedInSlot + deletedRows.size)
            if (!zeroEventsSuspicion && !partialReadSuspicion) {
                for (row in absentRows) {
                    store.deleteDeletedBookingEvent(row.bookingId, slot.calendarId)
                    pruneMarkerIfNoEventsLeft(row.bookingId, stats)
                }
            }
        }

        val parsedEvents = events.map { ParsedEvent(it, BookingSync.parseDescription(it.description)) }

        // A. Tombstone events: footer id of a tombstoned booking, or this calendar's deletion rows.
        val tombstoneBookingForEvent = HashMap<Long, Long>()
        val tombstoneRowForEvent = HashMap<Long, DeletedBookingEventEntity>()
        val candidateEvents = ArrayList<ParsedEvent>(parsedEvents.size)
        for (entry in parsedEvents) {
            val eventId = entry.event.eventId
            val deletedRow = deletedRowsByEventId[eventId]
            val footerBookingId = entry.parsed.bookingId
            if (deletedRow != null) {
                tombstoneBookingForEvent[eventId] = deletedRow.bookingId
                tombstoneRowForEvent[eventId] = deletedRow
            } else if (footerBookingId != null && markers.containsKey(footerBookingId)) {
                tombstoneBookingForEvent[eventId] = footerBookingId
            } else {
                candidateEvents.add(entry)
            }
        }
        val handledTombstoneEventIds = HashSet<Long>()
        for ((eventId, bookingId) in tombstoneBookingForEvent) {
            if (gateway.deleteEvent(eventId)) {
                stats.deletedTombstoned++
                tombstoneRowForEvent[eventId]?.let { row ->
                    store.deleteDeletedBookingEvent(row.bookingId, slot.calendarId)
                }
                // A legacy unknown-event row is cleared once an event for this booking id was
                // actually deleted in a valid slot (finalized after every slot was pulled cleanly).
                if (store.getDeletedBookingEventsForBooking(bookingId).any {
                        it.calendarId == CalendarSlotLogic.LEGACY_UNKNOWN_CALENDAR_ID
                    }
                ) {
                    stats.legacyDeletedBookingIds.add(bookingId)
                }
                pruneMarkerIfNoEventsLeft(bookingId, stats)
            } else {
                stats.tombstoneDeleteFailures++
            }
            handledTombstoneEventIds.add(eventId)
        }

        // B. Duplicate footer ids within this slot.
        val byFooter = LinkedHashMap<Long, MutableList<ParsedEvent>>()
        val noFooter = ArrayList<ParsedEvent>()
        for (entry in candidateEvents) {
            val footerId = entry.parsed.bookingId
            if (footerId != null) byFooter.getOrPut(footerId) { mutableListOf() }.add(entry) else noFooter.add(entry)
        }
        val deleteAsExtra = HashSet<Long>()
        val deleteAsStray = HashSet<Long>()
        val leaveUntouched = HashSet<Long>()

        for ((footerId, group) in byFooter) {
            val booking = bookings[footerId]
            when {
                booking == null -> group.drop(1).forEach { deleteAsExtra.add(it.event.eventId) }
                booking.status == BookingStatus.CANCELLED ->
                    group.forEach { deleteAsStray.add(it.event.eventId) }
                CalendarSlotLogic.isTargetForSlot(booking, slot) -> {
                    val linkedEventId = slotLinks[booking.id]?.eventId
                    val keeper = group.firstOrNull { it.event.eventId == linkedEventId } ?: group.first()
                    group.forEach { if (it.event.eventId != keeper.event.eventId) deleteAsExtra.add(it.event.eventId) }
                }
                else -> group.forEach { leaveUntouched.add(it.event.eventId) } // slot is not a target
            }
        }

        val eventIds = HashSet<Long>()

        // C. Process events in calendar order (DTSTART ascending).
        for (entry in parsedEvents) {
            val event = entry.event
            val parsed = entry.parsed
            val eventId = event.eventId
            if (eventId in handledTombstoneEventIds) continue

            if (eventId in deleteAsExtra) {
                if (gateway.deleteEvent(eventId)) stats.deletedDuplicates++
                continue
            }
            if (eventId in deleteAsStray) {
                if (gateway.deleteEvent(eventId)) {
                    stats.deletedDuplicates++
                    val cancelledBooking = parsed.bookingId?.let { bookings[it] }
                        ?: linksByEventId[eventId]?.let { bookings[it.bookingId] }
                    if (cancelledBooking != null) store.deleteBookingEvent(cancelledBooking.id, slot.slotKey)
                }
                continue
            }
            if (eventId in leaveUntouched) continue

            val start = event.startEpochDay
            val end = if (event.endEpochDay > start) event.endEpochDay else start + 1

            val existing = parsed.bookingId?.let { bookings[it] }
                ?: linksByEventId[eventId]?.let { bookings[it.bookingId] }

            if (existing != null) {
                if (existing.status == BookingStatus.CANCELLED) {
                    // Stray event pointing at a cancelled booking: delete it, never resurrect.
                    if (gateway.deleteEvent(eventId)) {
                        stats.deletedDuplicates++
                        store.deleteBookingEvent(existing.id, slot.slotKey)
                    }
                    continue
                }
                if (!CalendarSlotLogic.isTargetForSlot(existing, slot)) {
                    // Same footer id in a calendar this booking does not belong to: leave untouched.
                    continue
                }

                eventIds.add(eventId)

                // A pending local edit must win over the calendar copies until phase 3 pushes it.
                if (existing.dirty) continue

                val title = BookingSync.parseTitle(event.title, activeUnitNames, event.status)
                // The placeholder "Booked" is never a real guest name when the event is privacy
                // formatted (minimal footer, no human lines) — on ANY slot, even a non-privacy one
                // (for example a stale copy after a failed privacy-off push, a copied event, or a
                // public calendar reconnected elsewhere). The privacy-slot guard also keeps the old
                // behaviour for a privacy calendar; a real name typed there is still accepted.
                val placeholderGuest = BookingSync.isPrivacyPlaceholder(title.guestName, parsed) ||
                    (slot.shareOnlyDates && title.guestName.equals(BookingSync.PRIVACY_GUEST, ignoreCase = true))
                val guestName = if (placeholderGuest) existing.guestName else title.guestName
                val snapshot = SyncSnapshot(
                    guestName = guestName,
                    unitId = existing.unitId,
                    checkInEpochDay = start,
                    checkOutEpochDay = end,
                    status = event.status,
                    totalAmount = parsed.totalAmount ?: existing.totalAmount,
                    advanceAmount = parsed.advanceAmount ?: existing.advanceAmount,
                    adults = parsed.adults ?: existing.adults,
                    children = parsed.children ?: existing.children,
                    source = parsed.source ?: existing.source,
                    // Missing human lines keep existing values instead of blanking them.
                    phone = parsed.phone ?: existing.phone,
                    notes = parsed.notes ?: existing.notes
                ).normalized()
                val eventSignature = snapshot.signature()
                val currentSignature = BookingSync.signatureOf(existing)
                val link = slotLinks[existing.id]

                if (eventSignature == currentSignature) {
                    // Equal: only make sure this slot has a link row with the current event id/uid.
                    // If the event's content mode does not match this slot (a minimal privacy event
                    // in a non-privacy slot or a full event in a privacy slot), do not mark a stale
                    // link as current: the next pending push rewrites that calendar in the right mode.
                    val isPlaceholder = BookingSync.isPrivacyPlaceholder(title.guestName, parsed)
                    val contentModeMatches = if (slot.shareOnlyDates) isPlaceholder else !isPlaceholder
                    val needsLinkRefresh = link == null || link.calendarId != slot.calendarId || link.eventId != eventId ||
                        link.eventUid != event.uid || link.syncedSignature != eventSignature
                    if (contentModeMatches && needsLinkRefresh) {
                        store.upsertBookingEvent(
                            BookingEventEntity(existing.id, slot.slotKey, slot.calendarId, eventId, event.uid, eventSignature)
                        )
                    }
                } else {
                    // External edit in this calendar: apply to the booking, mark dirty so the other
                    // target copies are updated in phase 3, and record this copy as already current.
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
                        lastSyncedSignature = eventSignature,
                        dirty = true,
                        updatedAt = now
                    )
                    store.updateBooking(updatedBooking)
                    bookings[existing.id] = updatedBooking
                    store.upsertBookingEvent(
                        BookingEventEntity(existing.id, slot.slotKey, slot.calendarId, eventId, event.uid, eventSignature)
                    )
                    stats.updated++
                }
                continue
            }

            // D. Unknown event: import as a new booking.
            eventIds.add(eventId)
            val title = BookingSync.parseTitle(event.title, activeUnitNames, event.status)
            var notes = parsed.notes.orEmpty()
            val resolvedUnitId: Long?
            if (slot.kind == CalendarSlotKind.ROOM) {
                // The room calendar wins: everything created there belongs to that room, whatever the title says.
                resolvedUnitId = slot.unitId
            } else {
                val suffix = title.unitSuffix
                val isWholeVilla = suffix == null || suffix.equals(BookingSync.WHOLE_VILLA, ignoreCase = true)
                resolvedUnitId = if (isWholeVilla) {
                    null
                } else {
                    units.firstOrNull { it.isActive && it.name.trim().equals(suffix, ignoreCase = true) }?.id
                }
                if (!isWholeVilla && resolvedUnitId == null) {
                    val noteLine = "Calendar room \"$suffix\" did not match a room, so it was saved as Whole Villa."
                    notes = if (notes.isBlank()) noteLine else "$notes $noteLine"
                }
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
                source = BookingSource.OTHER,
                phone = parsed.phone ?: "",
                notes = notes
            ).normalized()
            val eventSignature = snapshot.signature()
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
                calendarEventId = null,
                calendarEventUid = null,
                createdAt = now,
                updatedAt = now,
                dirty = false,
                lastSyncedSignature = eventSignature
            )
            val newId = store.insertBooking(newBooking)
            // Belt and braces: an automatically assigned id must never stay suppressed by an old tombstone.
            if (store.getTombstone(newId) != null) store.deleteTombstone(newId)
            store.upsertBookingEvent(
                BookingEventEntity(newId, slot.slotKey, slot.calendarId, eventId, event.uid, eventSignature)
            )
            bookings[newId] = newBooking.copy(id = newId)
            stats.imported++
        }

        // D2. Calendar-side deletion for this slot, guarded against an empty or partial calendar.
        val currentSlotLinks = store.getBookingEventsForSlot(slot.slotKey).associateBy { it.bookingId }
        val linkedPairs = bookings.values.mapNotNull { booking ->
            if (booking.status == BookingStatus.CANCELLED || booking.dirty) return@mapNotNull null
            if (!CalendarSlotLogic.isTargetForSlot(booking, slot)) return@mapNotNull null
            val link = currentSlotLinks[booking.id] ?: return@mapNotNull null
            if (link.calendarId != slot.calendarId) return@mapNotNull null
            booking to link
        }
        val missing = linkedPairs.filter { (_, link) -> link.eventId !in eventIds }
        if (missing.isEmpty()) return PullResult(false, 0)

        val emptyCalendarSuspicion = linkedPairs.isNotEmpty() && eventIds.isEmpty()
        val massMissingSuspicion = missing.size > 1 && missing.size * 4 > linkedPairs.size
        if ((emptyCalendarSuspicion || massMissingSuspicion) && !overrideMissingGuard) {
            return PullResult(true, missing.size)
        }

        for ((booking, _) in missing) {
            // CAS on updatedAt: only an unedited, clean booking is cancelled here. Its copies in other
            // calendars are removed by phase 3 (cancelled bookings target no slots).
            if (store.cancelBookingCas(booking.id, booking.updatedAt, now)) {
                bookings[booking.id] = booking.copy(status = BookingStatus.CANCELLED, dirty = true, updatedAt = now)
                stats.cancelled++
            }
        }
        return PullResult(false, 0)
    }

    companion object {
        const val MAX_PUSH_ATTEMPTS = 4
        const val TOMBSTONE_MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
        const val OUT_OF_SYNC_WARNING =
            "Calendar looks out of sync — no bookings were cancelled. Sync again to check, or accept these deletions only if you really deleted them in your calendar."
    }
}
