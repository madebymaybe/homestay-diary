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
    val ownerAccount: String = ""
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

    fun propertyName(): String
    fun setPropertyName(name: String)
}
