package io.github.madebymaybe.homestaydiary.sync

import io.github.madebymaybe.homestaydiary.data.BackupData
import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.BookingEventEntity
import io.github.madebymaybe.homestaydiary.data.DeletedBookingEntity
import io.github.madebymaybe.homestaydiary.data.DeletedBookingEventEntity
import io.github.madebymaybe.homestaydiary.data.ExternalBlockEntity
import io.github.madebymaybe.homestaydiary.data.IcalFeedEntity
import io.github.madebymaybe.homestaydiary.data.UnitEntity
import io.github.madebymaybe.homestaydiary.domain.BookingStatus

/** Shared in-memory fakes for pure-JVM tests of the sync, source and restore logic. */

class FakeSyncSettings(
    slots: List<CalendarSlot> = emptyList(),
    property: String = "Test Homestay"
) : SyncSettingsProvider {
    var slots: List<CalendarSlot> = slots.toList()
    var lastSync: Long = 0L
    var lastRun: Long = 0L
    var deviceIds: Set<Long> = emptySet()
    var property: String = property
    val calendarPrivacyDefaults = LinkedHashMap<Long, Boolean>()
    val deviceMappings = LinkedHashMap<Long, Long?>()

    /** Sets the room mapping for a mirrored device calendar (null = Whole Villa). */
    fun mapDeviceCalendar(calendarId: Long, unitId: Long?) {
        deviceMappings[calendarId] = unitId
    }

    private fun connectedIds(): Set<Long> = slots.filter { it.isConnected }.map { it.calendarId }.toSet()

    override fun calendarSlots(): List<CalendarSlot> = slots

    override fun saveCalendarSlot(slot: CalendarSlot) {
        // A calendar can only belong to one slot: never silently reassign it from another slot.
        if (CalendarSlotLogic.findCalendarConflict(slots, slot) != null) return
        slots = slots.filter { it.slotKey != slot.slotKey } + slot
        if (slot.isConnected) calendarPrivacyDefaults[slot.calendarId] = slot.shareOnlyDates
        deviceIds = deviceIds - connectedIds()
    }

    override fun removeCalendarSlot(slotKey: String) {
        slots = slots.filter { it.slotKey != slotKey }
    }

    override fun rememberedShareOnlyDates(calendarId: Long): Boolean? = calendarPrivacyDefaults[calendarId]

    override fun rememberShareOnlyDates(calendarId: Long, shareOnlyDates: Boolean) {
        calendarPrivacyDefaults[calendarId] = shareOnlyDates
    }

    override fun markSlotShareOnlyDatesSynced(slotKey: String, shareOnlyDates: Boolean) {
        slots = slots.map { slot ->
            if (slot.slotKey == slotKey) slot.copy(syncedShareOnlyDates = shareOnlyDates) else slot
        }
    }

    override fun lastSyncAt(): Long = lastSync
    override fun setLastSyncAt(millis: Long) {
        lastSync = millis
    }

    override fun lastSyncRunAt(): Long = lastRun
    override fun setLastSyncRunAt(millis: Long) {
        lastRun = millis
    }

    override fun deviceSourceCalendarIds(): Set<Long> = deviceIds
    override fun setDeviceSourceCalendarIds(ids: Set<Long>) {
        deviceIds = ids - connectedIds()
    }

    override fun deviceCalendarUnitId(calendarId: Long): Long? =
        if (calendarId in deviceSourceCalendarIds()) deviceMappings[calendarId] else null

    override fun propertyName(): String = property
    override fun setPropertyName(name: String) {
        property = name
    }
}

class InMemoryCalendarSyncStore : CalendarSyncStore {
    val bookings = LinkedHashMap<Long, BookingEntity>()
    val units = LinkedHashMap<Long, UnitEntity>()
    val bookingEvents = LinkedHashMap<Pair<Long, String>, BookingEventEntity>()
    val tombstones = LinkedHashMap<Long, DeletedBookingEntity>()
    val deletedEvents = LinkedHashMap<Pair<Long, Long>, DeletedBookingEventEntity>()
    private var nextId: Long = 1L

    fun seedUnit(unit: UnitEntity): InMemoryCalendarSyncStore {
        units[unit.id] = unit
        return this
    }

    fun seedBooking(booking: BookingEntity): InMemoryCalendarSyncStore {
        bookings[booking.id] = booking
        if (booking.id >= nextId) nextId = booking.id + 1
        return this
    }

    fun seedBookingEvent(link: BookingEventEntity): InMemoryCalendarSyncStore {
        bookingEvents[link.bookingId to link.slotKey] = link
        return this
    }

    fun seedTombstone(tombstone: DeletedBookingEntity): InMemoryCalendarSyncStore {
        tombstones[tombstone.bookingId] = tombstone
        return this
    }

    fun seedDeletedEvent(row: DeletedBookingEventEntity): InMemoryCalendarSyncStore {
        deletedEvents[row.bookingId to row.calendarId] = row
        return this
    }

    fun linksOf(bookingId: Long): List<BookingEventEntity> = bookingEvents.values.filter { it.bookingId == bookingId }

    override suspend fun getBooking(id: Long): BookingEntity? = bookings[id]

    override suspend fun getAllBookings(): List<BookingEntity> = bookings.values.toList()

    override suspend fun insertBooking(booking: BookingEntity): Long {
        val id = if (booking.id != 0L) booking.id else nextId++
        if (id >= nextId) nextId = id + 1
        bookings[id] = booking.copy(id = id)
        return id
    }

    override suspend fun updateBooking(booking: BookingEntity) {
        bookings[booking.id] = booking
    }

    override suspend fun getUnits(): List<UnitEntity> = units.values.sortedWith(compareBy({ it.sortOrder }, { it.id }))

    override suspend fun getUnit(id: Long): UnitEntity? = units[id]

    override suspend fun clearDirtyCas(id: Long, seenUpdatedAt: Long, signature: String?): Boolean {
        val current = bookings[id] ?: return false
        if (current.updatedAt != seenUpdatedAt) return false
        bookings[id] = current.copy(dirty = false, lastSyncedSignature = signature)
        return true
    }

    override suspend fun cancelBookingCas(id: Long, seenUpdatedAt: Long, updatedAt: Long): Boolean {
        val current = bookings[id] ?: return false
        if (current.updatedAt != seenUpdatedAt || current.dirty) return false
        bookings[id] = current.copy(status = BookingStatus.CANCELLED, dirty = true, updatedAt = updatedAt)
        return true
    }

    override suspend fun getAllBookingEvents(): List<BookingEventEntity> = bookingEvents.values.toList()

    override suspend fun getBookingEventsForBooking(bookingId: Long): List<BookingEventEntity> =
        bookingEvents.values.filter { it.bookingId == bookingId }

    override suspend fun getBookingEventsForSlot(slotKey: String): List<BookingEventEntity> =
        bookingEvents.values.filter { it.slotKey == slotKey }

    override suspend fun upsertBookingEvent(link: BookingEventEntity) {
        bookingEvents[link.bookingId to link.slotKey] = link
    }

    override suspend fun deleteBookingEvent(bookingId: Long, slotKey: String) {
        bookingEvents.remove(bookingId to slotKey)
    }

    override suspend fun clearSignaturesForSlot(slotKey: String) {
        val keys = bookingEvents.keys.filter { it.second == slotKey }
        for (key in keys) {
            val link = bookingEvents.getValue(key)
            bookingEvents[key] = link.copy(syncedSignature = null)
        }
    }

    override suspend fun clearBookingEventsForSlot(slotKey: String) {
        bookingEvents.keys.removeAll { it.second == slotKey }
    }

    override suspend fun getTombstones(): List<DeletedBookingEntity> = tombstones.values.toList()

    override suspend fun getTombstone(bookingId: Long): DeletedBookingEntity? = tombstones[bookingId]

    override suspend fun deleteTombstone(bookingId: Long) {
        tombstones.remove(bookingId)
    }

    override suspend fun getDeletedBookingEvents(): List<DeletedBookingEventEntity> = deletedEvents.values.toList()

    override suspend fun getDeletedBookingEventsForBooking(bookingId: Long): List<DeletedBookingEventEntity> =
        deletedEvents.values.filter { it.bookingId == bookingId }

    override suspend fun getDeletedBookingEventsForCalendar(calendarId: Long): List<DeletedBookingEventEntity> =
        deletedEvents.values.filter { it.calendarId == calendarId }

    override suspend fun deleteDeletedBookingEvent(bookingId: Long, calendarId: Long) {
        deletedEvents.remove(bookingId to calendarId)
    }

    override suspend fun expireDeletedBookingEvents(cutoff: Long, connectedCalendarIds: Set<Long>): Int {
        val before = deletedEvents.size
        deletedEvents.entries.removeAll { (_, row) ->
            row.calendarId !in connectedCalendarIds && row.deletedAt < cutoff
        }
        return before - deletedEvents.size
    }

    override suspend fun pruneTombstoneMarkersWithoutEvents(): Int {
        val withEvents = deletedEvents.keys.map { it.first }.toSet()
        val before = tombstones.size
        // Keep markers that still carry unmigrated v0.2 legacy columns; they are not orphans yet.
        tombstones.entries.removeAll { (id, marker) ->
            id !in withEvents &&
                marker.calendarEventId == null &&
                marker.calendarEventUid == null &&
                marker.calendarId == null
        }
        return before - tombstones.size
    }

    override suspend fun deleteBookingWithTombstones(
        bookingId: Long,
        deletedEvents: List<DeletedBookingEventEntity>,
        marker: DeletedBookingEntity?
    ) {
        bookings.remove(bookingId)
        bookingEvents.keys.removeAll { it.first == bookingId }
        for (row in deletedEvents) this.deletedEvents[row.bookingId to row.calendarId] = row
        if (marker != null) tombstones[marker.bookingId] = marker
    }

    override suspend fun applyLegacyLinkMigration(plan: LegacyLinkMigrationPlan) {
        for (link in plan.bookingLinks) {
            bookingEvents.putIfAbsent(link.bookingId to link.slotKey, link)
        }
        for (row in plan.deletedEvents) deletedEvents[row.bookingId to row.calendarId] = row
        for (id in plan.bookingIdsToClear) {
            bookings[id]?.let { bookings[id] = it.copy(calendarEventId = null, calendarEventUid = null) }
        }
        for (id in plan.markerIdsToClear) {
            tombstones[id]?.let { tombstones[id] = it.copy(calendarEventId = null, calendarEventUid = null, calendarId = null) }
        }
        pruneTombstoneMarkersWithoutEvents()
    }
}

class FakeCalendarGateway : CalendarGateway {
    /** Used when no per-calendar validation is registered. */
    var validation: CalendarValidation = CalendarValidation(true)
    val validationByCalendarId = HashMap<Long, CalendarValidation>()
    var queryUnreadable: Boolean = false
    val unreadableCalendars = HashSet<Long>()
    var deleteSucceeds: Boolean = true
    val failDeleteCalendars = HashSet<Long>()
    val failDeleteEventIds = HashSet<Long>()
    /** Calendars whose upsertEvent fails (returns null) in the next sync. */
    val failUpsertCalendars = HashSet<Long>()

    val readable = mutableListOf<CalendarInfo>()
    val eventsByCalendar = LinkedHashMap<Long, LinkedHashMap<Long, CalendarEvent>>()
    val deletedEventIds = mutableListOf<Long>()
    val upsertCalls = mutableListOf<UpsertCall>()
    val upsertedBookings = mutableListOf<BookingEntity>()
    val queryCounts = HashMap<Long, Int>()
    var queryCalls: Int = 0
    var validateCalls: Int = 0
    var nextEventId: Long = 500L
    var nextCalendarId: Long = 50L

    data class UpsertCall(
        val calendarId: Long,
        val bookingId: Long,
        val guestName: String,
        val existingEventId: Long?,
        val shareOnlyDates: Boolean = false
    )

    /** Optional hook called at the start of upsertEvent (used to simulate a concurrent edit during push). */
    var onUpsert: ((calendarId: Long, existing: CalendarEventRef?, booking: BookingEntity) -> Unit)? = null

    fun eventsOf(calendarId: Long): Map<Long, CalendarEvent> = eventsByCalendar[calendarId].orEmpty()

    fun seedEvent(
        calendarId: Long,
        eventId: Long,
        startEpochDay: Long,
        endEpochDay: Long,
        title: String,
        description: String,
        status: BookingStatus = BookingStatus.CONFIRMED,
        uid: String? = "uid-$eventId"
    ): CalendarEvent {
        val map = eventsByCalendar.getOrPut(calendarId) { LinkedHashMap() }
        val event = CalendarEvent(eventId, uid, title, description, startEpochDay, endEpochDay, status)
        map[eventId] = event
        if (eventId >= nextEventId) nextEventId = eventId + 1
        return event
    }

    override suspend fun getWritableCalendars(): List<CalendarInfo> = readable.toList()

    override suspend fun getReadableCalendars(): List<CalendarInfo> = readable.toList()

    override suspend fun createCalendar(accountName: String, accountType: String, displayName: String): CreatedCalendar {
        val id = nextCalendarId++
        return CreatedCalendar(id, accountName, accountType, displayName, accountName)
    }

    override suspend fun validateCalendar(connection: CalendarConnection): CalendarValidation {
        validateCalls++
        return validationByCalendarId[connection.calendarId] ?: validation
    }

    override suspend fun findEventByBookingId(calendarId: Long, bookingId: Long): CalendarEventRef? {
        val event = eventsByCalendar[calendarId]?.values?.firstOrNull {
            BookingSync.parseDescription(it.description).bookingId == bookingId
        } ?: return null
        return CalendarEventRef(event.eventId, event.uid)
    }

    override suspend fun queryEvents(calendarId: Long): List<CalendarEvent>? {
        queryCalls++
        queryCounts[calendarId] = (queryCounts[calendarId] ?: 0) + 1
        if (queryUnreadable || calendarId in unreadableCalendars) return null
        return eventsOf(calendarId).values.sortedWith(compareBy({ it.startEpochDay }, { it.eventId }))
    }

    override suspend fun upsertEvent(
        calendarId: Long,
        booking: BookingEntity,
        unitName: String?,
        existingEventId: Long?,
        shareOnlyDates: Boolean
    ): CalendarEventRef? {
        if (calendarId in failUpsertCalendars) {
            upsertCalls.add(UpsertCall(calendarId, booking.id, booking.guestName, existingEventId, shareOnlyDates))
            return null
        }
        val map = eventsByCalendar.getOrPut(calendarId) { LinkedHashMap() }
        val existing = existingEventId?.takeIf { map.containsKey(it) }
        onUpsert?.invoke(calendarId, existing?.let { CalendarEventRef(it, map[it]?.uid) }, booking)
        val id = existing ?: nextEventId++
        val snapshot = BookingSync.snapshotOf(booking)
        map[id] = CalendarEvent(
            eventId = id,
            uid = map[id]?.uid ?: "uid-$id",
            title = if (shareOnlyDates) {
                BookingSync.privacyTitleFor(booking, unitName)
            } else {
                BookingSync.titleFor(snapshot.guestName, snapshot.status, unitName)
            },
            description = if (shareOnlyDates) {
                BookingSync.encodePrivateDescription(booking)
            } else {
                BookingSync.encodeDescription(booking)
            },
            startEpochDay = snapshot.checkInEpochDay,
            endEpochDay = snapshot.checkOutEpochDay,
            status = snapshot.status
        )
        upsertCalls.add(UpsertCall(calendarId, booking.id, booking.guestName, existingEventId, shareOnlyDates))
        upsertedBookings.add(booking)
        return CalendarEventRef(id, map[id]?.uid)
    }

    override suspend fun deleteEvent(eventId: Long): Boolean {
        deletedEventIds.add(eventId)
        val owner = eventsByCalendar.entries.firstOrNull { it.value.containsKey(eventId) }
        if (!deleteSucceeds || eventId in failDeleteEventIds || (owner != null && owner.key in failDeleteCalendars)) {
            return false
        }
        owner?.value?.remove(eventId)
        return true
    }
}

class FakeDeviceCalendarReader : DeviceCalendarReader {
    val calendars = LinkedHashMap<Long, DeviceCalendarEvents>()

    override suspend fun readCalendarEvents(calendarId: Long): DeviceCalendarEvents? = calendars[calendarId]
}

class InMemorySourceStore : ExternalSourceStore {
    val units = LinkedHashMap<Long, UnitEntity>()
    val feeds = LinkedHashMap<Long, IcalFeedEntity>()
    val feedBlocks = LinkedHashMap<Long, MutableList<ExternalBlockEntity>>()
    val deviceBlocks = LinkedHashMap<String, MutableList<ExternalBlockEntity>>()

    fun seedUnit(unit: UnitEntity): InMemorySourceStore {
        units[unit.id] = unit
        return this
    }

    override suspend fun getUnit(unitId: Long): UnitEntity? = units[unitId]

    fun seedFeed(feed: IcalFeedEntity): InMemorySourceStore {
        feeds[feed.id] = feed
        return this
    }

    fun seedBlocks(feedId: Long, blocks: List<ExternalBlockEntity>) {
        feedBlocks[feedId] = blocks.toMutableList()
    }

    override suspend fun getFeed(feedId: Long): IcalFeedEntity? = feeds[feedId]

    override suspend fun getAllFeeds(): List<IcalFeedEntity> = feeds.values.toList()

    override suspend fun getEnabledFeeds(): List<IcalFeedEntity> = feeds.values.filter { it.enabled }

    override suspend fun countBlocksForFeed(feedId: Long): Int = feedBlocks[feedId]?.size ?: 0

    override suspend fun setFeedEnabled(feedId: Long, enabled: Boolean): Boolean {
        val feed = feeds[feedId] ?: return false
        feeds[feedId] = feed.copy(enabled = enabled)
        return true
    }

    override suspend fun replaceFeedBlocks(
        feedId: Long,
        blocks: List<ExternalBlockEntity>,
        fetchedAt: Long,
        lastError: String?,
        emptyStreak: Int
    ): Boolean {
        val feed = feeds[feedId] ?: return false
        feedBlocks[feedId] = blocks.toMutableList()
        feeds[feedId] = feed.copy(lastFetchedAt = fetchedAt, lastError = lastError, emptyStreak = emptyStreak)
        return true
    }

    override suspend fun keepBlocksAndRecordEmpty(feedId: Long, message: String, emptyStreak: Int): Boolean {
        val feed = feeds[feedId] ?: return false
        feeds[feedId] = feed.copy(lastError = message, emptyStreak = emptyStreak)
        return true
    }

    override suspend fun updateFetchError(feedId: Long, message: String) {
        val feed = feeds[feedId] ?: return
        feeds[feedId] = feed.copy(lastError = message)
    }

    override suspend fun deleteFeedAndBlocks(feedId: Long) {
        feeds.remove(feedId)
        feedBlocks.remove(feedId)
    }

    override suspend fun replaceDeviceBlocks(sourceKey: String, blocks: List<ExternalBlockEntity>) {
        deviceBlocks[sourceKey] = blocks.toMutableList()
    }

    override suspend fun deleteAllDeviceBlocks() {
        deviceBlocks.clear()
    }

    override suspend fun deleteDeviceBlocksNotInSourceKeys(sourceKeys: List<String>) {
        deviceBlocks.keys.retainAll(sourceKeys.toSet())
    }
}

class FakeIcalFetcher : IcalFetcher {
    var body: String = ""
    var error: Exception? = null
    val requestedUrls = mutableListOf<String>()

    override suspend fun fetch(url: String): String {
        requestedUrls.add(url)
        error?.let { throw it }
        return body
    }
}

class InMemoryRestoreStore : BackupRestoreStore {
    val bookings = LinkedHashMap<Long, BookingEntity>()
    val units = LinkedHashMap<Long, UnitEntity>()
    val feeds = LinkedHashMap<Long, IcalFeedEntity>()
    val tombstones = LinkedHashMap<Long, DeletedBookingEntity>()
    val bookingEvents = LinkedHashMap<Pair<Long, String>, BookingEventEntity>()
    val deletedEvents = LinkedHashMap<Pair<Long, Long>, DeletedBookingEventEntity>()

    override suspend fun getBookings(): List<BookingEntity> = bookings.values.toList()

    override suspend fun getBookingEvents(): List<BookingEventEntity> = bookingEvents.values.toList()

    override suspend fun getDeletedBookingEventsForBooking(bookingId: Long): List<DeletedBookingEventEntity> =
        deletedEvents.values.filter { it.bookingId == bookingId }

    override suspend fun deleteDeletedBookingEvent(bookingId: Long, calendarId: Long) {
        deletedEvents.remove(bookingId to calendarId)
    }

    override suspend fun deleteTombstone(bookingId: Long) {
        tombstones.remove(bookingId)
    }

    override suspend fun replaceAll(
        data: BackupData,
        restoredIds: Set<Long>,
        removedEvents: List<DeletedBookingEventEntity>,
        removedMarkers: List<DeletedBookingEntity>,
        now: Long
    ) {
        bookings.clear()
        units.clear()
        feeds.clear()
        bookingEvents.clear()
        data.units.forEach { units[it.id] = it }
        data.bookings.forEach { booking ->
            bookings[booking.id] = booking.copy(
                calendarEventId = null,
                calendarEventUid = null,
                lastSyncedSignature = null,
                dirty = booking.status != BookingStatus.CANCELLED,
                updatedAt = now,
                createdAt = if (booking.createdAt > 0) booking.createdAt else now
            )
        }
        data.feeds.forEach { feeds[it.id] = it.copy(lastFetchedAt = null, lastError = null, emptyStreak = 0) }
        deletedEvents.keys.removeAll { it.first in restoredIds }
        tombstones.keys.removeAll(restoredIds)
        removedEvents.forEach { deletedEvents[it.bookingId to it.calendarId] = it }
        removedMarkers.forEach { tombstones[it.bookingId] = it }
    }
}
