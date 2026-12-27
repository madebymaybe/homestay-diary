package io.github.madebymaybe.homestaydiary.sync

/** Identity of one connected calendar as stored for a slot and re-validated on every sync. */
data class CalendarConnection(
    val calendarId: Long = -1L,
    val accountName: String = "",
    val accountType: String = "",
    val displayName: String = "",
    val ownerAccount: String = ""
) {
    val isConnected: Boolean get() = calendarId != -1L
}

enum class CalendarSlotKind { SHARED, ROOM }

/**
 * One calendar connection "slot": the optional shared calendar (all bookings) or a per-room
 * calendar. Slots live in SharedPreferences keyed by [slotKey]: "shared" or "room:<unitId>".
 */
data class CalendarSlot(
    val slotKey: String,
    val kind: CalendarSlotKind,
    /** null for SHARED; the room id for ROOM. */
    val unitId: Long?,
    /** Provider _id; -1 = not connected. */
    val calendarId: Long = -1L,
    val accountName: String = "",
    val accountType: String = "",
    val displayName: String = "",
    val ownerAccount: String = "",
    /**
     * Privacy mode for public calendars (for example a calendar shared with go-mmt): events show
     * only "Booked · <room>" and a minimal machine footer, never guest names, phone or amounts.
     */
    val shareOnlyDates: Boolean = false,
    /**
     * The privacy mode that was last pushed/synced for this slot's links. Persisted so a privacy
     * change (even after a restart or a restored preference) is detected and rewrites the slot.
     */
    val syncedShareOnlyDates: Boolean? = null
) {
    val isConnected: Boolean get() = calendarId != -1L

    fun toConnection(): CalendarConnection = CalendarConnection(
        calendarId = calendarId,
        accountName = accountName,
        accountType = accountType,
        displayName = displayName,
        ownerAccount = ownerAccount
    )

    companion object {
        const val SHARED_SLOT_KEY = "shared"
        const val ROOM_SLOT_PREFIX = "room:"

        fun shared(): CalendarSlot = CalendarSlot(SHARED_SLOT_KEY, CalendarSlotKind.SHARED, null)

        fun room(unitId: Long): CalendarSlot = CalendarSlot("$ROOM_SLOT_PREFIX$unitId", CalendarSlotKind.ROOM, unitId)

        fun roomKey(unitId: Long): String = "$ROOM_SLOT_PREFIX$unitId"
    }
}

/** Small settings surface needed by the sync, external-source and backup-restore logic. */
interface SyncSettingsProvider {
    fun calendarSlots(): List<CalendarSlot>
    fun saveCalendarSlot(slot: CalendarSlot)
    fun removeCalendarSlot(slotKey: String)

    fun lastSyncAt(): Long
    fun setLastSyncAt(millis: Long)

    fun lastSyncRunAt(): Long
    fun setLastSyncRunAt(millis: Long)

    fun deviceSourceCalendarIds(): Set<Long>
    fun setDeviceSourceCalendarIds(ids: Set<Long>)

    /** Room a mirrored device calendar blocks (null = Whole Villa, the default). */
    fun deviceCalendarUnitId(calendarId: Long): Long?

    /** Privacy mode last used for a calendar id (kept even after its slot is disconnected). */
    fun rememberedShareOnlyDates(calendarId: Long): Boolean?
    fun rememberShareOnlyDates(calendarId: Long, shareOnlyDates: Boolean)

    /** Records which privacy mode the slot's links were last synced with (persisted in slots JSON). */
    fun markSlotShareOnlyDatesSynced(slotKey: String, shareOnlyDates: Boolean)

    fun propertyName(): String
    fun setPropertyName(name: String)
}
