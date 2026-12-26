package io.github.madebymaybe.homestaydiary.sync

import io.github.madebymaybe.homestaydiary.data.BackupData
import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.DeletedBookingEntity
import io.github.madebymaybe.homestaydiary.data.ExternalBlockEntity
import io.github.madebymaybe.homestaydiary.data.IcalFeedEntity
import io.github.madebymaybe.homestaydiary.data.UnitEntity
import io.github.madebymaybe.homestaydiary.domain.BookingStatus

/** Shared in-memory fakes for pure-JVM tests of the sync, source and restore logic. */

class FakeSyncSettings(
    connection: CalendarConnection = CalendarConnection(),
    property: String = "Test Homestay"
) : SyncSettingsProvider {
    var connection: CalendarConnection = connection
    var lastSync: Long = 0L
    var lastRun: Long = 0L
    var deviceIds: Set<Long> = emptySet()
    var property: String = property

    override fun calendarConnection(): CalendarConnection = connection
    override fun saveCalendarConnection(connection: CalendarConnection) {
        this.connection = connection
        deviceIds = deviceIds - connection.calendarId
    }

    override fun clearCalendarConnection() {
        connection = CalendarConnection()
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
        deviceIds = ids - connection.calendarId
    }

    override fun propertyName(): String = property
    override fun setPropertyName(name: String) {
        property = name
    }
}

class InMemoryCalendarSyncStore : CalendarSyncStore {
    val bookings = LinkedHashMap<Long, BookingEntity>()
    val units = LinkedHashMap<Long, UnitEntity>()
    val tombstones = LinkedHashMap<Long, DeletedBookingEntity>()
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

    fun seedTombstone(tombstone: DeletedBookingEntity): InMemoryCalendarSyncStore {
        tombstones[tombstone.bookingId] = tombstone
        return this
    }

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

    override suspend fun getPendingForCalendarPush(): List<BookingEntity> =
        bookings.values.filter { it.dirty || (it.calendarEventId == null && it.status != BookingStatus.CANCELLED) }

    override suspend fun updateSyncStateCas(
        id: Long,
        seenUpdatedAt: Long,
        eventId: Long?,
        eventUid: String?,
        signature: String?
    ): Boolean {
        val current = bookings[id] ?: return false
        if (current.updatedAt != seenUpdatedAt) return false
        bookings[id] = current.copy(
            calendarEventId = eventId,
            calendarEventUid = eventUid,
            dirty = false,
            lastSyncedSignature = signature
        )
        return true
    }

    override suspend fun markCancelledFromCalendarCas(
        id: Long,
        seenUpdatedAt: Long,
        updatedAt: Long,
        signature: String?
    ): Boolean {
        val current = bookings[id] ?: return false
        if (current.updatedAt != seenUpdatedAt || current.dirty) return false
        bookings[id] = current.copy(
            status = BookingStatus.CANCELLED,
            calendarEventId = null,
            calendarEventUid = null,
            dirty = false,
            lastSyncedSignature = signature,
            updatedAt = updatedAt
        )
        return true
    }

    override suspend fun getTombstones(): List<DeletedBookingEntity> = tombstones.values.toList()

    override suspend fun getTombstone(bookingId: Long): DeletedBookingEntity? = tombstones[bookingId]

    override suspend fun upsertTombstone(tombstone: DeletedBookingEntity) {
        tombstones[tombstone.bookingId] = tombstone
    }

    override suspend fun deleteTombstone(bookingId: Long) {
        tombstones.remove(bookingId)
    }

    override suspend fun deleteBookingWithTombstone(bookingId: Long, tombstone: DeletedBookingEntity) {
        bookings.remove(bookingId)
        tombstones[tombstone.bookingId] = tombstone
    }

    override suspend fun clearBookingCalendarLinks() {
        for ((id, booking) in bookings.toList()) {
            bookings[id] = booking.copy(
                calendarEventId = null,
                calendarEventUid = null,
                lastSyncedSignature = null,
                dirty = booking.status != BookingStatus.CANCELLED
            )
        }
    }
}

class FakeCalendarGateway : CalendarGateway {
    var validation: CalendarValidation = CalendarValidation(true)
    var queryUnreadable: Boolean = false
    var deleteSucceeds: Boolean = true

    val readable = mutableListOf<CalendarInfo>()
    val events = LinkedHashMap<Long, CalendarEvent>()
    val deletedEventIds = mutableListOf<Long>()
    val upsertedBookings = mutableListOf<BookingEntity>()
    var queryCalls: Int = 0
    var validateCalls: Int = 0
    var nextEventId: Long = 500L
    var nextCalendarId: Long = 50L

    /** Optional hook called at the start of upsertEvent, used to simulate a concurrent edit during push. */
    var onUpsert: ((CalendarEventRef?, BookingEntity) -> Unit)? = null

    fun seedEvent(
        eventId: Long,
        startEpochDay: Long,
        endEpochDay: Long,
        title: String,
        description: String,
        status: BookingStatus = BookingStatus.CONFIRMED,
        uid: String? = "uid-$eventId"
    ): CalendarEvent {
        val event = CalendarEvent(eventId, uid, title, description, startEpochDay, endEpochDay, status)
        events[eventId] = event
        if (eventId >= nextEventId) nextEventId = eventId + 1
        return event
    }

    override suspend fun getWritableCalendars(): List<CalendarInfo> = readable.toList()

    override suspend fun getReadableCalendars(): List<CalendarInfo> = readable.toList()

    override suspend fun createCalendar(accountName: String, accountType: String): CreatedCalendar? {
        val id = nextCalendarId++
        return CreatedCalendar(id, accountName, accountType, "Homestay Diary", accountName)
    }

    override suspend fun validateCalendar(connection: CalendarConnection): CalendarValidation {
        validateCalls++
        return validation
    }

    override suspend fun findEventByBookingId(calendarId: Long, bookingId: Long): CalendarEventRef? {
        // Prefer the event already linked by footer id. Real provider returns the first matching row.
        val event = events.values.firstOrNull { BookingSync.parseDescription(it.description).bookingId == bookingId }
            ?: return null
        return CalendarEventRef(event.eventId, event.uid)
    }

    override suspend fun queryEvents(calendarId: Long): List<CalendarEvent>? {
        queryCalls++
        if (queryUnreadable) return null
        return events.values.sortedWith(compareBy({ it.startEpochDay }, { it.eventId }))
    }

    override suspend fun upsertEvent(calendarId: Long, booking: BookingEntity, unitName: String?): CalendarEventRef? {
        val existingId = booking.calendarEventId?.takeIf { events.containsKey(it) }
        onUpsert?.invoke(existingId?.let { CalendarEventRef(it, events[it]?.uid) }, booking)
        val id = existingId ?: nextEventId++
        val snapshot = BookingSync.snapshotOf(booking)
        events[id] = CalendarEvent(
            eventId = id,
            uid = events[id]?.uid ?: "uid-$id",
            title = BookingSync.titleFor(snapshot.guestName, snapshot.status, unitName),
            description = BookingSync.encodeDescription(booking),
            startEpochDay = snapshot.checkInEpochDay,
            endEpochDay = snapshot.checkOutEpochDay,
            status = snapshot.status
        )
        upsertedBookings.add(booking)
        return CalendarEventRef(id, events[id]?.uid)
    }

    override suspend fun deleteEvent(eventId: Long): Boolean {
        deletedEventIds.add(eventId)
        if (!deleteSucceeds) return false
        events.remove(eventId)
        return true
    }
}

class FakeDeviceCalendarReader : DeviceCalendarReader {
    val calendars = LinkedHashMap<Long, DeviceCalendarEvents>()

    override suspend fun readCalendarEvents(calendarId: Long): DeviceCalendarEvents? = calendars[calendarId]
}

class InMemorySourceStore : ExternalSourceStore {
    val feeds = LinkedHashMap<Long, IcalFeedEntity>()
    val feedBlocks = LinkedHashMap<Long, MutableList<ExternalBlockEntity>>()
    val deviceBlocks = LinkedHashMap<String, MutableList<ExternalBlockEntity>>()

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

    override suspend fun getBookings(): List<BookingEntity> = bookings.values.toList()

    override suspend fun deleteTombstone(bookingId: Long) {
        tombstones.remove(bookingId)
    }

    override suspend fun replaceAll(
        data: BackupData,
        removedTombstones: List<DeletedBookingEntity>,
        restoredIds: Set<Long>,
        now: Long
    ) {
        bookings.clear()
        units.clear()
        feeds.clear()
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
        tombstones.keys.removeAll(restoredIds)
        removedTombstones.forEach { tombstones[it.bookingId] = it }
    }
}
